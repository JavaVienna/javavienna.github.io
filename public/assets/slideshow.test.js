/* Unit tests for the pure slideshow logic. Run: node --test public/assets/ */
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { nextIndex, initSlideshows } = require('./slideshow.js');

test('nextIndex wraps around', () => {
  assert.equal(nextIndex(0, 3), 1);
  assert.equal(nextIndex(1, 3), 2);
  assert.equal(nextIndex(2, 3), 0);
});

test('nextIndex is safe for empty / single', () => {
  assert.equal(nextIndex(0, 0), 0);
  assert.equal(nextIndex(0, 1), 0);
  assert.equal(nextIndex(5, 1), 0);
});

test('initSlideshows is a no-op without a document/window', () => {
  assert.doesNotThrow(() => initSlideshows(null, null));
});
