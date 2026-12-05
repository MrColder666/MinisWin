// `wait_for_dom_stable`: resolve when the DOM stops changing.
//
// Injected as (async function(__a){ <this body> })(__a); __a =
//   {timeout, quietMs, intervalMs}
// Polls the mutation count every intervalMs and reports the first window in
// which no mutation was observed for quietMs, or a timeout with what it saw.

var timeout = (__a && __a.timeout) || 5000;
var quietMs = (__a && __a.quietMs) || 600;
var intervalMs = (__a && __a.intervalMs) || 250;

var mutations = 0;
var observer = null;
try {
  observer = new MutationObserver(function (records) {
    mutations += records.length;
  });
  observer.observe(document.documentElement || document, {
    childList: true,
    subtree: true,
    attributes: true,
    characterData: true
  });
} catch (e) {
  observer = null;
}

function sleep(ms) {
  return new Promise(function (resolve) { setTimeout(resolve, ms); });
}

var started = Date.now();
var lastChange = started;
var lastCount = 0;
var intervals = 0;
var stable = false;

while (Date.now() - started < timeout) {
  await sleep(intervalMs);
  intervals++;
  if (mutations !== lastCount) {
    lastCount = mutations;
    lastChange = Date.now();
    continue;
  }
  if (Date.now() - lastChange >= quietMs) {
    stable = true;
    break;
  }
}

if (observer) {
  try { observer.disconnect(); } catch (e) { /* already gone */ }
}

return {
  stable: stable,
  mutations: mutations,
  waitedMs: Date.now() - started,
  intervals: intervals,
  readyState: document.readyState,
  url: location.href
};
