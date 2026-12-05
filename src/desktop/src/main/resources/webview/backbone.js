// DOM skeleton for `get_backbone`.
//
// Emits a simplified tree — one line per element: depth, tag, id/class/role,
// a short text snippet and an index — so a model can see the shape of a page
// without the full markup. Landmark/interactive roles are kept even when deep;
// presentational wrappers are collapsed.
//
// Injected as (function(__a){ <this body> })(__a); __a = {maxDepth, maxNodes}.

var maxDepth = (__a && __a.maxDepth) || 4;
var maxNodes = (__a && __a.maxNodes) || 300;
var INTERESTING = /^(a|button|input|select|textarea|form|img|h1|h2|h3|h4|table|ul|ol|li|article|main|nav|header|footer|section|aside|label|video|audio|canvas)$/i;
var SKIP = /^(script|style|noscript|svg|path|meta|link|head|template)$/i;

var lines = [];
var count = 0;
var truncated = false;

function describe(el) {
  var s = el.tagName.toLowerCase();
  if (el.id) s += '#' + el.id;
  var cls = (el.className && el.className.toString ? el.className.toString().trim() : '');
  if (cls) {
    var parts = cls.split(/\s+/).slice(0, 3).join('.');
    if (parts) s += '.' + parts;
  }
  var role = el.getAttribute && el.getAttribute('role');
  if (role) s += ' [role=' + role + ']';
  if (s.length > 120) s = s.slice(0, 117) + '...';
  return s;
}

function ownText(el) {
  var own = '';
  for (var i = 0; i < el.childNodes.length; i++) {
    var n = el.childNodes[i];
    if (n.nodeType === 3) own += n.nodeValue;
  }
  own = own.replace(/\s+/g, ' ').trim();
  if (!own && INTERESTING.test(el.tagName)) {
    own = (el.innerText || '').replace(/\s+/g, ' ').trim();
  }
  return own.length > 80 ? own.slice(0, 77) + '...' : own;
}

function walk(el, depth) {
  if (count >= maxNodes) { truncated = true; return; }
  if (!el || el.nodeType !== 1) return;
  if (SKIP.test(el.tagName)) return;

  var snippet = ownText(el);
  var line = '';
  for (var i = 0; i < depth; i++) line += '  ';
  line += describe(el);
  if (snippet) line += ' — "' + snippet + '"';
  lines.push(line);
  count++;

  if (depth >= maxDepth) {
    // Do not descend further, but say how much was folded away.
    var hidden = el.querySelectorAll('*').length;
    if (hidden > 0) {
      var pad = '';
      for (var j = 0; j <= depth; j++) pad += '  ';
      lines.push(pad + '… ' + hidden + ' descendant element(s)');
    }
    return;
  }

  for (var c = 0; c < el.children.length; c++) walk(el.children[c], depth + 1);
}

if (document.body) walk(document.body, 0);

return {
  tree: lines.join('\n'),
  nodes: count,
  truncated: truncated,
  title: document.title || '',
  url: location.href
};
