// docs.js: small helpers for the site. No dependencies; re-run on every instant page load.
//
// Motion: a <figure class="scene"> (docs/hooks/motion.py) imports the 3D player, assets/motion/motion.js, when it
// comes near the screen. A <video data-autoplay> plays while it is in view and never under reduced motion, when it
// shows its first frame with controls instead. The landing page's [data-story] imports the same player at once.
// Landing sections ease in once as they scroll into view, and so do figures where the browser cannot tie them to the
// scroll itself (stylesheets/motion.css, section 4).
//
// The list of a page's sections on a phone (docs/overrides/partials/words.html) is a popover and opens by itself; here
// it learns to close after a tap and to mark the section you are in.
//
// A table inside <div class="filterable" data-id="route" data-key="2"> gets a filter box above it and an anchor on
// every row, named from the text of column data-key (1-based), so links like api/#get-api-status work.

(function () {
  "use strict";

  function slug(text) {
    return text.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "");
  }

  function filterable(box) {
    if (box.dataset.ready) return;
    box.dataset.ready = "1";
    var key = parseInt(box.dataset.key || "1", 10) - 1;
    var tables = box.querySelectorAll("table");
    var rows = [];
    var used = {};
    tables.forEach(function (table) {
      table.querySelectorAll("tbody tr").forEach(function (row) {
        var cells = row.children;
        var name = (cells[0] ? cells[0].textContent : "") + " " + (cells[key] ? cells[key].textContent : "");
        var id = slug(name);
        if (id && !used[id]) {
          used[id] = true;
          row.id = id;
        }
        rows.push({ row: row, text: row.textContent.toLowerCase() });
      });
    });

    var bar = document.createElement("div");
    bar.className = "filter";
    var label = document.createElement("label");
    var span = document.createElement("span");
    span.className = "filter__label";
    span.textContent = "Filter";
    var input = document.createElement("input");
    input.type = "search";
    input.placeholder = box.dataset.placeholder || "Type to filter rows";
    input.setAttribute("aria-controls", Array.prototype.map.call(tables, function (t, i) {
      t.id = t.id || (box.dataset.id || "rows") + "-table-" + i;
      return t.id;
    }).join(" "));
    var out = document.createElement("output");
    out.setAttribute("aria-live", "polite");
    label.append(span, input);
    bar.append(label, out);
    box.parentNode.insertBefore(bar, box);

    function count(shown) {
      out.textContent = shown === rows.length ? rows.length + " rows" : shown + " of " + rows.length;
    }
    input.addEventListener("input", function () {
      var words = input.value.toLowerCase().split(/\s+/).filter(Boolean);
      var shown = 0;
      rows.forEach(function (r) {
        var hit = words.every(function (w) { return r.text.indexOf(w) !== -1; });
        r.row.hidden = !hit;
        if (hit) shown += 1;
      });
      tables.forEach(function (table) {
        var any = table.querySelector("tbody tr:not([hidden])");
        var wrap = table.closest(".md-typeset__scrollwrap") || table;
        wrap.classList.toggle("is-empty", !any);
      });
      count(shown);
    });
    count(rows.length);
  }

  function target() {
    document.querySelectorAll("tr.is-target").forEach(function (row) { row.classList.remove("is-target"); });
    var id = decodeURIComponent(location.hash.slice(1));
    var row = id && document.getElementById(id);
    if (row && row.tagName === "TR") {
      row.classList.add("is-target");
      row.scrollIntoView({ block: "center" });
    }
  }

  var still = window.matchMedia("(prefers-reduced-motion: reduce)");

  function scenes() {
    var figures = document.querySelectorAll("figure.scene[data-scene]:not([data-loading])");
    if (!figures.length || !("IntersectionObserver" in window)) return;
    var near = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (!entry.isIntersecting) return;
        var figure = entry.target;
        near.unobserve(figure);
        figure.dataset.loading = "yes";
        // import() in a classic script resolves against the script, so the page-relative path is made whole.
        import(new URL(figure.dataset.motion, document.baseURI).href).then(function (motion) {
          return motion.mount(figure);
        }).catch(function () {
          figure.classList.add("is-failed");
        });
      });
    }, { rootMargin: "500px 0px" });
    figures.forEach(function (figure) {
      figure.classList.add("is-armed");
      near.observe(figure);
    });
  }

  // The one duck of the large pictures: the landing page's, which acts out the chapter in front of the reader, and the
  // one a chapter page opens with. It walks from one page into the next.
  function story() {
    var root = document.querySelector("[data-story]:not([data-loading]), [data-opening]:not([data-loading])");
    if (!root) return;
    root.dataset.loading = "yes";
    import(new URL(root.dataset.motion, document.baseURI).href).then(function (motion) {
      return root.dataset.story === undefined ? motion.unfold(root) : motion.tell(root);
    }).catch(function () {
      root.classList.add("is-failed");
    });
  }

  function clips() {
    var videos = document.querySelectorAll("video[data-autoplay]:not([data-watched])");
    if (!videos.length) return;
    if (still.matches || !("IntersectionObserver" in window)) {
      videos.forEach(function (video) {
        video.dataset.watched = "yes";
        video.controls = true;
        video.preload = "metadata";
      });
      return;
    }
    var seen = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        var video = entry.target;
        if (entry.intersectionRatio > 0.35) {
          video.preload = "auto";
          var playing = video.play();
          if (playing && playing.catch) playing.catch(function () { video.controls = true; });
        } else {
          video.pause();
        }
      });
    }, { threshold: [0, 0.35, 0.7] });
    videos.forEach(function (video) {
      video.dataset.watched = "yes";
      seen.observe(video);
    });
  }

  // The sections of a page, and a soft way to the near ones. A jump across half a page stays a jump.
  function sections() {
    var sheet = document.getElementById("sections");
    if (!sheet || sheet.dataset.ready) return;
    sheet.dataset.ready = "1";
    var links = Array.prototype.slice.call(sheet.querySelectorAll("a"));
    sheet.addEventListener("click", function (event) {
      if (event.target.closest("a") && sheet.hidePopover) sheet.hidePopover();
    });
    sheet.addEventListener("beforetoggle", function (event) {
      if (event.newState !== "open") return;
      var here = links.filter(function (link) {
        var heading = document.getElementById(decodeURIComponent(link.hash.slice(1)));
        return heading && heading.getBoundingClientRect().top < window.innerHeight * 0.4;
      }).pop();
      links.forEach(function (link) {
        if (link === here) link.setAttribute("aria-current", "true");
        else link.removeAttribute("aria-current");
      });
    });
  }

  // Material gives code its copy button only below a page's opening. The first command of the Quickstart stands in it.
  function firstCommand() {
    document.querySelectorAll(".open pre > code:not([tabindex])").forEach(function (code, i) {
      var pre = code.parentNode;
      pre.id = pre.id || "__first_" + i;
      code.tabIndex = 0;
      var nav = document.createElement("nav");
      nav.className = "md-code__nav";
      var button = document.createElement("button");
      button.className = "md-code__button";
      button.title = "Copy to clipboard";
      button.dataset.clipboardTarget = "#" + pre.id + " > code";
      button.dataset.mdType = "copy";
      nav.append(button);
      pre.insertBefore(nav, code);
    });
  }

  // The copy button answers where it was pressed. Material announces a copy that worked in its dialog; that is the sign.
  var pressed = null;
  function copies() {
    var dialog = document.querySelector(".md-dialog");
    if (!dialog || dialog.dataset.watched) return;
    dialog.dataset.watched = "yes";
    new MutationObserver(function () {
      if (!pressed || !dialog.classList.contains("md-dialog--active")) return;
      var button = pressed;
      pressed = null;
      button.classList.add("is-copied");
      setTimeout(function () { button.classList.remove("is-copied"); }, 1800);
    }).observe(dialog, { attributes: true, attributeFilter: ["class"] });
  }
  document.addEventListener("click", function (event) {
    var button = event.target.closest && event.target.closest(".md-code__button, .ask__command button");
    if (button) pressed = button;
  }, true);

  // Code whose lines go on past the edge says so.
  function longLines() {
    var codes = document.querySelectorAll(".md-typeset pre > code:not([data-measured])");
    if (!codes.length || !("ResizeObserver" in window)) return;
    function look(code) {
      var over = code.scrollWidth - code.clientWidth;
      code.classList.toggle("is-long", over > 4);
      code.classList.toggle("is-end", code.scrollLeft > over - 8);
    }
    var sizes = new ResizeObserver(function (entries) { entries.forEach(function (entry) { look(entry.target); }); });
    codes.forEach(function (code) {
      code.dataset.measured = "yes";
      code.addEventListener("scroll", function () { look(code); }, { passive: true });
      sizes.observe(code);
    });
  }

  // "Give your duck a home": the house beside the steps has what the reader has done so far. Without this script, and
  // on paper, it stands there complete.
  function setups() {
    if (!("IntersectionObserver" in window)) return;
    document.querySelectorAll(".setup:not([data-ready])").forEach(function (box) {
      box.dataset.ready = "yes";
      var steps = Array.prototype.slice.call(box.querySelectorAll(":scope > ol > li"));
      var parts = box.querySelectorAll("[data-part]");
      var reached = new Set();
      function show() {
        var here = steps.reduce(function (last, step, i) { return reached.has(step) ? i + 1 : last; }, 0);
        parts.forEach(function (part) { part.classList.toggle("is-off", Number(part.dataset.part) > here); });
        steps.forEach(function (step, i) {
          step.classList.toggle("is-done", i + 1 < here);
          step.classList.toggle("is-here", i + 1 === here);
        });
      }
      var line = new IntersectionObserver(function (entries) {
        entries.forEach(function (entry) {
          if (entry.isIntersecting || entry.boundingClientRect.top < 0) reached.add(entry.target);
          else reached.delete(entry.target);
        });
        show();
      }, { rootMargin: "0px 0px -34% 0px" });
      steps.forEach(function (step) { line.observe(step); });
      show();
    });
  }

  // Wide pictures reach over the side columns, and so does the next page's, so these step back while one passes.
  function passing() {
    document.body.classList.remove("is-passing");
    var wide = document.querySelectorAll(".md-content__inner > .clip:not(.clip--tall), .md-content__inner > .moves, .md-content__inner > p > :is(img, picture):only-child, .md-content__inner > .setup, .md-content__inner > ol:has(> li > p > picture:only-child), .next__on:has(.next__picture)");
    if (!wide.length || !("IntersectionObserver" in window)) return;
    var here = new Set();
    var band = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (entry.isIntersecting) here.add(entry.target);
        else here.delete(entry.target);
      });
      document.body.classList.toggle("is-passing", here.size > 0);
    }, { rootMargin: "0px 0px -45% 0px" });
    wide.forEach(function (picture) { band.observe(picture); });
  }

  // A soft way to a place on the same page. A jump across half a long page stays a jump; the landing page is one story,
  // so there every way is soft. This is not left to the stylesheet: the next page would slide from its end to its top.
  function glide(event) {
    var link = event.target.closest && event.target.closest('a[href*="#"]');
    if (!link || still.matches || link.pathname !== location.pathname) return;
    var place = document.getElementById(decodeURIComponent(link.hash.slice(1)));
    var far = document.querySelector(".landing") ? Infinity : window.innerHeight * 4;
    if (!place || Math.abs(place.getBoundingClientRect().top) > far) return;
    var page = document.documentElement;
    page.style.scrollBehavior = "smooth";
    setTimeout(function () { page.style.scrollBehavior = ""; }, 900);
  }

  function reveal() {
    if (still.matches || !("IntersectionObserver" in window)) return;
    var follows = window.CSS && CSS.supports && CSS.supports("animation-timeline: view()");
    var items = document.querySelectorAll(
      follows ? "[data-reveal]" : ".md-content__inner > figure, [data-reveal]"
    );
    var shown = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (!entry.isIntersecting) return;
        entry.target.classList.add("is-in");
        shown.unobserve(entry.target);
      });
    }, { rootMargin: "0px 0px -8% 0px" });
    items.forEach(function (item, i) {
      if (item.dataset.revealed) return;
      item.dataset.revealed = "yes";
      // Neighbours arrive a beat apart.
      var index = Array.prototype.indexOf.call(item.parentNode.children, item);
      item.style.setProperty("--beat", Math.min(index, 5) * 70 + "ms");
      item.classList.add("reveal");
      shown.observe(item);
    });
  }

  function ready() {
    document.querySelectorAll(".filterable").forEach(filterable);
    target();
    story();
    scenes();
    clips();
    sections();
    firstCommand();
    copies();
    longLines();
    setups();
    passing();
    reveal();
  }

  if (window.document$ && typeof window.document$.subscribe === "function") {
    window.document$.subscribe(ready);
  } else {
    document.addEventListener("DOMContentLoaded", ready);
  }
  window.addEventListener("hashchange", target);
  document.addEventListener("click", glide, true);
})();
