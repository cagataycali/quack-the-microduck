"""LocateAnything-3B on one NVIDIA GPU: a picture and some words in, one answer text per word out.

The model's own `generate` takes one question at a time and prepares the picture again for each. Here the picture is
read once, and every word is a row of its own, so that no word can get lost behind another. Decoding is greedy: the
same picture and words give the same boxes.

The loop is made after LocateAnything-3B-batch (MIT, see licenses/locateanything-batch.txt), with these changes: the
picture is prepared once, an answer that repeats itself is ended, shorter rows are filled up from the left, because
the model hides the token before its window by its place, and an answer ends where the model ends it, while the
original goes on to look for a box. A box is written in one go. Where the model wavers between two places, as with
several things of one kind, that box is written again, corner by corner, as NVIDIA's own code does."""

import importlib
import time

import torch
import torch.nn.functional as F
from transformers import AutoModel, AutoProcessor, AutoTokenizer

import answer

# Tokens the model writes at once: a whole box.
AHEAD = 6
# Tokens for one word. A box takes six.
LONGEST = 6 * (answer.MOST + 2)
# How likely another box has to be. The model tends to stop too early where there are several things of a kind, so
# less than a half.
MORE = 0.2
# Bytes of GPU memory it may take. It has needed 11.3 GB.
MEMORY = 14e9


def attention(q, k, v, q_cu_seqlens=None, k_cu_seqlens=None):
    """Attention over one picture. The original builds a mask that leaves nothing out, which keeps PyTorch from its
    fast path."""
    q, k, v = (part.transpose(0, 1).unsqueeze(0) for part in (q, k, v))
    return F.scaled_dot_product_attention(q, k, v).squeeze(0).transpose(0, 1).flatten(1)


class Engine:
    def __init__(self, path):
        there = torch.cuda.get_device_properties(0).total_memory
        torch.cuda.set_per_process_memory_fraction(min(1.0, MEMORY / there))
        torch.set_float32_matmul_precision("high")
        began = time.monotonic()
        ours = {"trust_remote_code": True, "local_files_only": True}
        self.tokens = AutoTokenizer.from_pretrained(path, **ours)
        self.processor = AutoProcessor.from_pretrained(path, **ours)
        model = AutoModel.from_pretrained(
            path, dtype=torch.bfloat16, attn_implementation="sdpa", use_safetensors=True, **ours
        )
        self.model = model.to("cuda").eval()
        self.pattern = importlib.import_module(type(self.model).__module__).handle_pattern
        vision = importlib.import_module(type(self.model.vision_model).__module__)
        vision.sdpa_attention = vision.VL_VISION_ATTENTION_FUNCTIONS["sdpa"] = attention
        self.ids = self.model.token_ids
        pad = self.tokens.pad_token_id
        self.pad = self.ids["im_end_token_id"] if pad is None else pad
        self.loaded = time.monotonic() - began

    def questions(self, picture, asked):
        """The prompt of every question as tokens, and the picture as the vision part takes it. An answer always
        begins with the word that was asked for, so that part is given."""
        chat = [
            {
                "role": "user",
                "content": [{"type": "image", "image": picture}, {"type": "text", "text": "\x00"}],
            }
        ]
        text = self.processor.py_apply_chat_template(chat, tokenize=False, add_generation_prompt=True)
        before, after = text.split("\x00")
        ready = self.processor(text=[before], images=[picture], videos=None, return_tensors="pt")
        head = ready["input_ids"][0].tolist()
        rows = [
            head
            + self.tokens(f"{answer.ASK}{word}.{after}<ref>{word}</ref>", add_special_tokens=False)[
                "input_ids"
            ]
            for word in asked
        ]
        grid = torch.as_tensor(ready["image_grid_hws"], dtype=torch.int32, device="cuda")
        return rows, ready["pixel_values"].to("cuda", torch.bfloat16), grid

    @torch.inference_mode()
    def ask(self, picture, asked, limits=None):
        """For each word its answer text, and how far above its limit the model was. With `limits` (see
        answer.limits), a word that is less sure ends at once."""
        rows, pixels, grid = self.questions(picture, asked)
        seen = self.model.mlp1(torch.cat(self.model.extract_feature(pixels, grid), dim=0))
        # What all questions begin with, the picture above all, is read once.
        same = 0
        while all(same < len(row) - 1 and row[same] == rows[0][same] for row in rows):
            same += 1
        head = torch.tensor([rows[0][:same]], device="cuda")
        past = self.model.language_model.model(
            input_ids=head,
            visual_features=seen,
            image_token_index=self.model.config.image_token_index,
            attention_mask=torch.ones_like(head),
            position_ids=torch.arange(same, device="cuda")[None],
            use_cache=True,
        ).past_key_values
        written, sure = self.write(rows, same, past, limits)
        return [
            (self.tokens.decode(row, skip_special_tokens=False), how) for row, how in zip(written, sure)
        ]

    def write(self, rows, same, past, limits):
        """Goes on until every row has ended. Rows that have are dropped, so names that are not there cost one
        round."""
        model, ids, many = self.model.language_model, self.ids, len(rows)
        written, boxes, tries = [[] for _ in rows], [[] for _ in rows], [0] * many
        sure, nothing = [0.0] * many, None
        past = tuple((k.expand(many, -1, -1, -1), v.expand(many, -1, -1, -1)) for k, v in past)
        valid = torch.ones((many, same), dtype=torch.long)
        # What the next round reads, before it fills in its window: at first the rest of each question.
        fresh, length, going = [row[same:] for row in rows], [len(row) for row in rows], list(range(many))
        while going:
            new, more, place = self.block(fresh, [length[b] - len(row) for b, row in zip(going, fresh)])
            window = torch.tensor(
                [[row[-1]] + [ids["default_mask_token_id"]] * (AHEAD - 1) for row in fresh]
            )
            there = torch.tensor([range(length[b] - 1, length[b] + AHEAD - 1) for b in going])
            valid = torch.cat([valid, more], dim=1)
            ahead = torch.ones((len(going), AHEAD), dtype=torch.long)
            out = model.model(
                input_ids=torch.cat([new, window], dim=1).cuda(),
                attention_mask=torch.cat([valid, ahead], dim=1).cuda(),
                position_ids=torch.cat([place, there], dim=1).cuda(),
                past_key_values=past,
                use_cache=True,
            )
            keep = valid.shape[1]
            past = tuple((k[:, :, :keep], v[:, :, :keep]) for k, v in out.past_key_values)
            choice, none = self.choose(model.lm_head(out[0][:, -AHEAD:]).float())
            found = [self.pattern(row, ids, "hybrid") for row in choice]
            if nothing is None:
                nothing = none
                for n in going if limits else ():
                    # Most words of a long list end here, before anything else is spent on them.
                    sure[n] = answer.surer(none[n], limits[n], (0, 0, 0, 0))
                    if sure[n] < 0:
                        found[n] = {"type": "im_end", "tokens": []}
            doubt = [n for n, step in enumerate(found) if step["type"] == "error_box"]
            if doubt:
                begun = [found[n]["tokens"] for n in doubt]
                spelt = self.spell(doubt, begun, past, valid, [length[going[n]] for n in doubt])
                for n, tokens in zip(doubt, spelt):
                    done = len(tokens) == AHEAD and tokens[-1] == ids["box_end_token_id"]
                    found[n] = {"type": "coord_box" if done else "im_end", "tokens": tokens if done else []}
            stay = []
            for n, (b, step) in enumerate(zip(going, found)):
                end = step["type"] in ("im_end", "empty_box")
                if step["type"] == "coord_box":
                    box = [t - ids["coord_start_token_id"] for t in step["tokens"][1:5]]
                    count = not limits or answer.surer(nothing[b], limits[b], box) >= 0
                    again = any(answer.shared(box, old) > answer.SAME for old in boxes[b])
                    tries[b] += 1
                    # A first box that is too large to be believed makes the rest of the answer no better.
                    end = again or not (count or boxes[b]) or tries[b] > answer.MOST
                    if count and not end:
                        boxes[b].append(box)
                        written[b] += step["tokens"]
                elif step["type"] != "im_end":
                    written[b] += step["tokens"]
                if end:
                    written[b].append(ids["im_end_token_id"])
                elif len(written[b]) < LONGEST:
                    stay.append(n)
            if not stay:
                break
            fresh = [found[n]["tokens"] for n in stay]
            going = [going[n] for n in stay]
            for b, row in zip(going, fresh):
                length[b] += len(row)
            if len(stay) < len(found):
                past = tuple((k[stay], v[stay]) for k, v in past)
                valid = valid[stay]
        return written, sure

    def spell(self, which, begun, past, valid, places):
        """The rest of a box one token at a time, for the rows that need it. What it reads is not kept: the finished
        box goes into the next round like any other."""
        low, high = self.ids["coord_start_token_id"], self.ids["coord_end_token_id"]
        past = tuple((k[which], v[which]) for k, v in past)
        valid = valid[which]
        tokens, fresh = [list(row) for row in begun], [list(row) for row in begun]
        for _ in range(AHEAD):
            new, more, place = self.block(fresh, places)
            places = [at + len(row) for at, row in zip(places, fresh)]
            valid = torch.cat([valid, more], dim=1)
            out = self.model.language_model(
                input_ids=new.cuda(),
                attention_mask=valid.cuda(),
                position_ids=place.cuda(),
                past_key_values=past,
                use_cache=True,
            )
            past = out.past_key_values
            fresh = [[] for _ in which]
            for n, token in enumerate(out.logits[:, -1].argmax(-1).tolist()):
                if len(tokens[n]) == AHEAD or tokens[n][-1] < 0:
                    continue
                corner = low <= token <= high and len(tokens[n]) < AHEAD - 1
                if not corner and token != self.ids["box_end_token_id"]:
                    token = -1
                tokens[n].append(token)
                fresh[n] = [token] if token >= 0 and len(tokens[n]) < AHEAD else []
            if not any(fresh):
                break
        return tokens

    def block(self, rows, start):
        """Rows of unequal length as one block: tokens, which of them count, and their places."""
        wide = max(map(len, rows))
        new = torch.full((len(rows), wide), self.pad, dtype=torch.long)
        valid = torch.zeros((len(rows), wide), dtype=torch.long)
        place = torch.ones((len(rows), wide), dtype=torch.long)
        for b, row in enumerate(rows):
            if row:
                new[b, -len(row) :] = torch.tensor(row)
                valid[b, -len(row) :] = 1
                place[b, -len(row) :] = torch.arange(start[b], start[b] + len(row))
        return new, valid, place

    def choose(self, logits):
        """The six most likely tokens of every row, put together as the model's own decoder does. Also how likely it
        is that nothing is there."""
        ids = self.ids
        probs = torch.softmax(logits, dim=-1)
        best = probs.argmax(-1)
        first, inner = probs[:, 0], probs[:, 1:]
        low, high = ids["coord_start_token_id"], ids["coord_end_token_id"]

        def full(name):
            return torch.full((len(probs), 1), ids[name], device=probs.device)

        empty = (
            (first[:, ids["box_start_token_id"]] >= 0.7)
            & (inner[:, 0, ids["none_token_id"]] > 0.2)
            & (inner[:, 1, ids["box_end_token_id"]] > 0.2)
            & (inner[:, 2, ids["null_token_id"]] > 0.1)
            & (inner[:, 3, ids["null_token_id"]] > 0.1)
        )
        # The original looks for a box here even when the model writes its end mark, and so adds wrong ones.
        over = first[:, ids["box_start_token_id"]] < MORE
        closing = [ids["box_end_token_id"], ids["null_token_id"], ids["im_end_token_id"]]
        chance, top = inner[:, :4].topk(4, dim=-1)
        corner = (top >= low) & (top <= high)
        box = ~empty & ~over & (inner[:, 4, closing].sum(-1) >= 0.2) & corner.any(-1).all(-1)
        first_corner = corner.long().argmax(-1, keepdim=True)
        corners = top.gather(-1, first_corner).squeeze(-1)
        # The model's own rule for a corner that could be in two places. Zero is no corner, so it is written again.
        apart = top.where(corner, -1).max(-1).values - top.where(corner, 1 << 30).min(-1).values
        likely = chance.gather(-1, first_corner).squeeze(-1)
        corners = corners.masked_fill((likely < 0.9) & (corner.sum(-1) > 1) & (apart > 60), 0)
        top = inner.topk(5, dim=-1).indices
        text = (top < low) | (top > high)
        name = ~empty & ~box & (first[:, ids["ref_start_token_id"]] >= 0.6) & text.any(-1).all(-1)
        words = top.gather(-1, text.long().argmax(-1, keepdim=True)).squeeze(-1)
        nothing = [ids[t + "_token_id"] for t in ("box_start", "none", "box_end", "null", "null", "null")]
        best = torch.where(name[:, None], torch.cat([full("ref_start_token_id"), words], 1), best)
        whole = torch.cat([full("box_start_token_id"), corners, full("box_end_token_id")], 1)
        best = torch.where(box[:, None], whole, best)
        best = torch.where(empty[:, None], torch.tensor([nothing], device=best.device), best)
        return best.cpu(), inner[:, 0, ids["none_token_id"]].tolist()
