// `scroll_and_collect`: scroll a virtualised / infinite timeline and collect the
// distinct items that pass by.
//
// Injected as (async function(__a){ <this body> })(__a); __a =
//   {itemSelector, keywords, scrollCount, amount, selector, direction}
// Returns {items: [{index, key, text, tag, selector}], total, scrollTop,
//          scrollHeight, viewportHeight, steps}.

var itemSelector = (__a && __a.itemSelector) || 'article, [role="article"], li, .item, .card';
var keywords = ((__a && __a.keywords) || []).map(function (k) { return (k || '').toLowerCase(); });
var steps = (__a && __a.scrollCount) || 10;
var amount = (__a && __a.amount) || 0;
var direction = (__a && __a.direction) || 'down';

function sleep(ms) {
  return new Promise(function (resolve) { setTimeout(resolve, ms); });
}

function frame() {
  return new Promise(function (resolve) {
    if (typeof requestAnimationFrame === 'function') requestAnimationFrame(function () { resolve(); });
    else setTimeout(resolve, 16);
  });
}

function cssPath(el) {
  if (!el || el.nodeType !== 1) return '';
  if (el.id) return '#' + el.id;
  var parts = [];
  var node = el;
  while (node && node.nodeType === 1 && parts.length < 5) {
    var part = node.tagName.toLowerCase();
    var parent = node.parentElement;
    if (parent) {
      var same = 0, index = 0;
      for (var i = 0; i < parent.children.length; i++) {
        if (parent.children[i].tagName === node.tagName) { same++; if (parent.children[i] === node) index = same; }
      }
      if (same > 1) part += ':nth-of-type(' + index + ')';
    }
    parts.unshift(part);
    node = parent;
  }
  return parts.join(' > ');
}

function collect(into) {
  var nodes = document.querySelectorAll(itemSelector);
  for (var i = 0; i < nodes.length; i++) {
    var el = nodes[i];
    var text = ((el.innerText || el.textContent || '') + '').replace(/\s+/g, ' ').trim();
    if (!text) continue;
    if (keywords.length) {
      var low = text.toLowerCase();
      var hit = false;
      for (var k = 0; k < keywords.length; k++) { if (low.indexOf(keywords[k]) !== -1) { hit = true; break; } }
      if (!hit) continue;
    }
    var key = text.slice(0, 180);
    if (into.seen[key]) continue;
    into.seen[key] = true;
    into.items.push({ index: into.items.length, key: key, tag: el.tagName.toLowerCase(), selector: cssPath(el), text: text.slice(0, 600) });
  }
}

var state = { items: [], seen: {} };
var startY = window.scrollY;
var viewportHeight = window.innerHeight;
var stepPx = amount > 0 ? amount : Math.max(200, Math.round(viewportHeight * 0.9));
var sign = direction === 'up' ? -1 : 1;

collect(state);
for (var s = 0; s < steps; s++) {
  var before = window.scrollY;
  window.scrollBy(0, sign * stepPx);
  await frame();
  await frame();
  await sleep(120);
  collect(state);
  if (window.scrollY === before && s > 2) break; // hit the end of the page
}

return {
  items: state.items,
  total: state.items.length,
  startY: Math.round(startY),
  scrollTop: Math.round(window.scrollY),
  scrollHeight: Math.max(document.documentElement ? document.documentElement.scrollHeight : 0, document.body ? document.body.scrollHeight : 0),
  viewportHeight: viewportHeight,
  steps: steps,
  itemSelector: itemSelector,
  url: location.href
};
