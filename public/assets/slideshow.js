/*
 * Auto-advancing banner slideshow for speaker branding pages (progressive enhancement:
 * with JS off, the first slide stays visible). Pure logic (nextIndex) is unit-tested in
 * slideshow.test.js; the DOM glue is gated behind an environment check so the module loads
 * under Node for the test without a DOM.
 *
 * Markup contract (see templates/layouts/speaker.html):
 *   <div data-slideshow data-interval="5"> interval in SECONDS
 *     <img data-slide ...> one per image (first has inline opacity:1, rest opacity:0)
 *     <button data-dot ...> optional, one per image
 */
(function (global) {
  'use strict';

  function nextIndex(current, count) {
    if (!count || count < 1) return 0;
    return (current + 1) % count;
  }

  function render(slides, dots, index) {
    for (var i = 0; i < slides.length; i++) {
      slides[i].style.opacity = i === index ? '1' : '0';
    }
    for (var j = 0; j < dots.length; j++) {
      dots[j].style.backgroundColor = j === index ? '#ffffff' : 'rgba(255,255,255,0.5)';
      dots[j].setAttribute('aria-current', j === index ? 'true' : 'false');
    }
  }

  function initOne(root, win) {
    var slides = root.querySelectorAll('[data-slide]');
    if (slides.length < 2) {
      // Single image: still paint the dot (if any), but nothing to animate.
      render(slides, root.querySelectorAll('[data-dot]'), 0);
      return;
    }
    var dots = root.querySelectorAll('[data-dot]');
    var seconds = parseInt(root.getAttribute('data-interval'), 10);
    if (!seconds || seconds < 1) seconds = 5;

    var current = 0;
    var timer = null;

    function go(index) {
      current = index;
      render(slides, dots, current);
    }
    function start() {
      stop();
      timer = win.setInterval(function () { go(nextIndex(current, slides.length)); }, seconds * 1000);
    }
    function stop() {
      if (timer) { win.clearInterval(timer); timer = null; }
    }

    for (var d = 0; d < dots.length; d++) {
      (function (idx) {
        dots[idx].addEventListener('click', function () { go(idx); start(); });
      })(d);
    }
    root.addEventListener('mouseenter', stop);
    root.addEventListener('mouseleave', start);

    go(0);
    start();
  }

  function initSlideshows(doc, win) {
    if (!doc || !win) return;
    var roots = doc.querySelectorAll('[data-slideshow]');
    for (var i = 0; i < roots.length; i++) initOne(roots[i], win);
  }

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = { nextIndex: nextIndex, initSlideshows: initSlideshows };
  }
  if (typeof document !== 'undefined' && typeof window !== 'undefined') {
    document.addEventListener('DOMContentLoaded', function () { initSlideshows(document, window); });
  }
})(typeof globalThis !== 'undefined' ? globalThis : this);
