"""The finder in locate/: the words in and the boxes out, without its model."""

import pytest

import answer

END = "<|im_end|>"


def box(*corners):
    return "<box>" + "".join(f"<{n}>" for n in corners) + "</box>"


def test_one_thing():
    assert answer.read("<ref>sock</ref>" + box(312, 144, 688, 902) + END) == (
        [[0.312, 0.144, 0.688, 0.902]],
        False,
    )


def test_several_things_of_one_kind():
    boxes, cut = answer.read("<ref>sock</ref>" + box(0, 0, 100, 100) + box(500, 500, 700, 600) + END)
    assert len(boxes) == 2 and not cut


@pytest.mark.parametrize("nothing", ["<box>none</box>", "<box>None</box>", "", "I cannot see one."])
def test_nothing_there(nothing):
    assert answer.read(nothing + END) == ([], False)


def test_an_answer_that_breaks_off_keeps_its_whole_boxes():
    assert answer.read(box(0, 0, 100, 100) + "<box><500><500><7") == ([[0, 0, 0.1, 0.1]], True)


def test_the_same_box_again_and_again_is_one_thing():
    boxes, cut = answer.read(box(100, 100, 400, 400) * 30 + box(101, 100, 400, 401))
    assert len(boxes) == 1 and cut


def test_not_more_than_most():
    many = "".join(box(n * 40, 0, n * 40 + 30, 30) for n in range(25))
    assert len(answer.read(many + END)[0]) == answer.MOST


def test_no_point_no_line_and_nothing_outside():
    assert answer.read(box(5, 5) + box(100, 100, 100, 500) + box(1, 1, 1200, 50) + END) == ([], False)


def test_corners_the_wrong_way_round():
    assert answer.read(box(600, 700, 200, 300) + END)[0] == [[0.2, 0.3, 0.6, 0.7]]


def test_no_score_is_made_up():
    assert all(len(found) == 4 for found in answer.read(box(1, 1, 90, 90) + END)[0])


@pytest.mark.parametrize(
    "sent, read",
    [
        ("sock</c>person", "sock person"),
        (" white\n basket. ", "white basket"),
        ("<|im_end|>red T", "red T"),
    ],
)
def test_words_lose_the_models_own_marks(sent, read):
    assert answer.clean(sent) == read


def test_words_stay_as_they_were_sent():
    assert answer.check([" Sock ", "red T"]) == [" Sock ", "red T"]
    assert answer.check(["sock", "red T", "sock"]) == ["sock", "red T"]


@pytest.mark.parametrize(
    "words", [[], "sock", [1], [""], ["<box>"], ["x" * 61], [str(n) for n in range(81)], None, {}]
)
def test_words_that_make_no_question(words):
    with pytest.raises(ValueError):
        answer.check(words)


def test_a_long_list_has_to_be_surer_than_typed_words():
    few, many = answer.limits(["cup", "3D printer"]), answer.limits(["cup", "3D printer", *"abcde"])
    assert all(a > b for a, b in zip(few, many)) and few[1] > few[0]
    assert answer.limits(["unknown"]) == [answer.OTHERS - answer.TYPED]


def test_the_surer_the_model_is_that_nothing_is_there_the_less_a_box_counts():
    small, large = (0, 0, 100, 100), (0, 0, 1000, 1000)
    assert answer.surer(0.001, -3, small) > 0 > answer.surer(0.2, -3, small)
    assert answer.surer(0.001, -3, large) < answer.surer(0.001, -3, small)
    assert answer.surer(0.0, -3, small) > 0 > answer.surer(1.0, -3, small)


def test_one_name_for_each_thing():
    here, nearly, away = [0.1, 0.1, 0.5, 0.5], [0.1, 0.1, 0.5, 0.51], [0.6, 0.6, 0.9, 0.9]
    found = [(1.0, "sofa", here), (2.0, "couch", nearly), (0.5, "sofa", away)]
    assert answer.tidy(found) == [found[1], found[2]]


def test_words_that_are_even_keep_the_first():
    assert answer.tidy([(0, "a", [0, 0, 1, 1]), (0, "b", [0, 0, 1, 1])]) == [(0, "a", [0, 0, 1, 1])]
