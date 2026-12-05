// Readability-style article extraction (heuristic).
//
// Vendoring Mozilla's Readability.js is ~50 KB of JS plus its own parser
// dependency; this is a compact scoring extractor with the same contract
// ({title, byline, excerpt, length, textContent, siteName, url}) built on the
// document the browser already parsed. It is injected by
// CefBrowserEngine (action get_readable) and wrapped by Kotlin:
//   (function(__a){ <this body> })(__a)
// so it must *return* a value.

var doc = document;
var body = doc.body;
if (!body) {
  return { title: doc.title || '', textContent: '', length: 0, error: 'no document body yet' };
}

var NEGATIVE = /-ad-|hidden|^ad$|^ads$|banner|combx|comment|com-|contact|disqus|extra|foot|header|menu|meta|outbrain|promo|related|scroll|share|shoutbox|sidebar|skyscraper|sponsor|shopping|tags|tool|widget|nav|social|cookie|popup|modal|newsletter|subscribe/i;
var POSITIVE = /article|body|content|entry|hentry|main|page|post|text|blog|story|column|prose/i;

function textLength(el) {
  var t = el.innerText || el.textContent || '';
  return t.trim().length;
}

function linkDensity(el) {
  var total = textLength(el);
  if (total <= 0) return 0;
  var links = el.querySelectorAll('a');
  var linkText = 0;
  for (var i = 0; i < links.length; i++) linkText += (links[i].innerText || links[i].textContent || '').trim().length;
  return linkText / total;
}

function scoreOf(el) {
  var score = 0;
  var tag = el.tagName;
  if (tag === 'ARTICLE') score += 15;
  else if (tag === 'MAIN') score += 12;
  else if (tag === 'SECTION') score += 8;
  else if (tag === 'DIV') score += 3;

  var signature = (el.className && el.className.toString ? el.className.toString() : '') + ' ' + (el.id || '');
  if (POSITIVE.test(signature)) score += 20;
  if (NEGATIVE.test(signature)) score -= 25;

  var paragraphs = el.querySelectorAll('p, pre, blockquote, li, td');
  var pText = 0;
  for (var j = 0; j < paragraphs.length; j++) {
    var len = textLength(paragraphs[j]);
    if (len > 25) pText += len;
  }
  score += pText / 100;
  score -= linkDensity(el) * 25;
  return score;
}

var candidates = [];
var all = body.querySelectorAll('article, main, section, div, td');
for (var k = 0; k < all.length; k++) {
  var el = all[k];
  var len = textLength(el);
  if (len < 120) continue;
  candidates.push({ el: el, score: scoreOf(el), len: len });
}

var best = null;
for (var m = 0; m < candidates.length; m++) {
  if (best == null || candidates[m].score > best.score) best = candidates[m];
}

// Short pages (a search result, a login form) have no article element at all:
// fall back to the whole body so get_readable still says something useful.
var root = body;
if (best != null && best.score > 5 && best.len > 250) root = best.el;

var clone = root.cloneNode(true);
var strip = clone.querySelectorAll('script, style, noscript, svg, iframe, form, button, nav, aside, footer');
for (var n = 0; n < strip.length; n++) {
  if (strip[n].parentNode) strip[n].parentNode.removeChild(strip[n]);
}

function normalise(text) {
  return (text || '')
    .replace(/\r\n?/g, '\n')
    .replace(/[ \t\f\v\u00a0]+/g, ' ')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

var content = normalise(clone.innerText || clone.textContent || '');

var byline = '';
var bylineEl = doc.querySelector('meta[name="author"]');
if (bylineEl) byline = bylineEl.getAttribute('content') || '';
if (!byline) {
  var rel = doc.querySelector('[rel="author"], .author, .byline, [itemprop="author"]');
  if (rel) byline = normalise(rel.innerText).slice(0, 120);
}

var siteName = '';
var siteEl = doc.querySelector('meta[property="og:site_name"]');
if (siteEl) siteName = siteEl.getAttribute('content') || '';

var descriptionEl = doc.querySelector('meta[name="description"], meta[property="og:description"]');

// Cap what travels back over the devtools channel: a model reading a page needs
// the article, not a megabyte of cookie banners.
var MAX = 60000;
var truncated = content.length > MAX;
if (truncated) content = content.slice(0, MAX);

return {
  title: normalise(doc.title).slice(0, 300),
  byline: byline.slice(0, 200),
  siteName: siteName.slice(0, 120),
  excerpt: normalise(descriptionEl && descriptionEl.getAttribute('content') || content.slice(0, 200)).slice(0, 400),
  length: content.length,
  truncated: truncated,
  textContent: content,
  url: location.href
};
