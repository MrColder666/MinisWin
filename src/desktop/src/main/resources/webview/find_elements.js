// `find_elements`: resolve a CSS selector and/or a text query to actionable
// elements.
//
// Injected as (function(__a){ <this body> })(__a); __a =
//   {selector, text, limit, visibleOnly}
// Returns [{tag, text, role, rect:{x,y,width,height}, selector, id, name,
//           type, href, index}] plus how many matched in total.

var selector = (__a && __a.selector) || '';
var text = (__a && __a.text) || '';
var limit = (__a && __a.limit) || 40;
var visibleOnly = (__a && __a.visibleOnly !== false);

function cssPath(el) {
  if (!el || el.nodeType !== 1) return '';
  if (el.id) return '#' + el.id;
  var parts = [];
  var node = el;
  while (node && node.nodeType === 1 && parts.length < 6) {
    var part = node.tagName.toLowerCase();
    var parent = node.parentElement;
    if (parent) {
      var same = 0;
      var index = 0;
      for (var i = 0; i < parent.children.length; i++) {
        if (parent.children[i].tagName === node.tagName) {
          same++;
          if (parent.children[i] === node) index = same;
        }
      }
      if (same > 1) part += ':nth-of-type(' + index + ')';
    }
    parts.unshift(part);
    if (node.id) { parts[0] = '#' + node.id; break; }
    node = parent;
  }
  return parts.join(' > ');
}

function isVisible(el) {
  if (!el.getClientRects || el.getClientRects().length === 0) return false;
  var style = window.getComputedStyle(el);
  if (!style) return true;
  if (style.visibility === 'hidden' || style.display === 'none') return false;
  if (parseFloat(style.opacity || '1') === 0) return false;
  return true;
}

function roleOf(el) {
  var role = el.getAttribute && el.getAttribute('role');
  if (role) return role;
  var tag = el.tagName.toLowerCase();
  if (tag === 'a') return el.hasAttribute('href') ? 'link' : 'generic';
  if (tag === 'button') return 'button';
  if (tag === 'input') return (el.getAttribute('type') || 'text').toLowerCase();
  if (tag === 'select') return 'combobox';
  if (tag === 'textarea') return 'textbox';
  if (/^h[1-6]$/.test(tag)) return 'heading';
  if (tag === 'img') return 'img';
  return tag;
}

var candidates = [];
if (selector) {
  var found = [];
  try {
    found = document.querySelectorAll(selector);
  } catch (e) {
    return { elements: [], count: 0, error: 'invalid selector: ' + selector };
  }
  for (var i = 0; i < found.length; i++) candidates.push(found[i]);
} else if (text) {
  var needle = text.toLowerCase();
  var all = document.querySelectorAll('a, button, input, select, textarea, [role], [onclick], summary, label, li, h1, h2, h3, h4, td, span, div');
  for (var j = 0; j < all.length; j++) {
    var el = all[j];
    var hay = ((el.innerText || el.value || el.getAttribute('aria-label') || el.getAttribute('placeholder') || '') + '').trim().toLowerCase();
    if (!hay) continue;
    if (hay.indexOf(needle) === -1) continue;
    // Prefer the innermost element: skip wrappers whose child already matches.
    var childMatch = false;
    for (var c = 0; c < el.children.length; c++) {
      var chHay = ((el.children[c].innerText || '') + '').trim().toLowerCase();
      if (chHay && chHay.indexOf(needle) !== -1) { childMatch = true; break; }
    }
    if (childMatch) continue;
    candidates.push(el);
  }
} else {
  return { elements: [], count: 0, error: 'find_elements needs a selector or text' };
}

var out = [];
var total = candidates.length;
for (var k = 0; k < candidates.length && out.length < limit; k++) {
  var node = candidates[k];
  if (!node || node.nodeType !== 1) continue;
  if (visibleOnly && !isVisible(node)) continue;
  var rect = node.getBoundingClientRect ? node.getBoundingClientRect() : { x: 0, y: 0, width: 0, height: 0 };
  out.push({
    index: k,
    tag: node.tagName.toLowerCase(),
    text: ((node.innerText || node.value || node.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim().slice(0, 200),
    role: roleOf(node),
    id: node.id || '',
    name: node.getAttribute && (node.getAttribute('name') || ''),
    type: node.getAttribute && (node.getAttribute('type') || ''),
    href: node.getAttribute && (node.getAttribute('href') || ''),
    selector: cssPath(node),
    rect: {
      x: Math.round(rect.x),
      y: Math.round(rect.y),
      width: Math.round(rect.width),
      height: Math.round(rect.height)
    }
  });
}

return { elements: out, count: total, returned: out.length, url: location.href };
