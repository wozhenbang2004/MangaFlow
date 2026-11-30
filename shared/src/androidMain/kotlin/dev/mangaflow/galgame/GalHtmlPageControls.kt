package dev.mangaflow.galgame

/** Installed before the first game script. Only this document's timers and rendering pause. */
internal const val GalHtmlPageControls = """
(() => {
  for (const name of ['RTCPeerConnection', 'webkitRTCPeerConnection', 'WebTransport']) {
    try { Object.defineProperty(window, name, {value: undefined, writable: false, configurable: false}); } catch (_) {}
  }
  const later = window.setTimeout.bind(window), clear = window.clearTimeout.bind(window);
  const frame = window.requestAnimationFrame.bind(window), cancelFrame = window.cancelAnimationFrame.bind(window);
  const entries = new Map();
  let next = 0, paused = false;
  function arm(id, item) {
    item.since = performance.now();
    const call = time => {
      if (paused || entries.get(id) !== item) return;
      if (item.repeat) { item.left = item.period; arm(id, item); }
      else entries.delete(id);
      if (item.frame) item.fn(time);
      else if (typeof item.fn === 'function') item.fn.apply(window, item.args);
      else window.eval(String(item.fn));
    };
    item.handle = item.frame ? frame(call) : later(call, item.left);
  }
  function add(fn, ms, args, repeat, isFrame) {
    const period = Math.max(0, Number(ms) || 0);
    const item = { fn, args, repeat, frame: isFrame, period, left: period, handle: null };
    const id = ++next;
    entries.set(id, item);
    if (!paused) arm(id, item);
    return id;
  }
  function disarm(item) {
    if (item.handle !== null) {
      if (item.frame) cancelFrame(item.handle); else clear(item.handle);
      item.handle = null;
    }
  }
  function remove(id) {
    const item = entries.get(id);
    if (item) { disarm(item); entries.delete(id); }
  }
  window.setTimeout = (fn, ms, ...args) => add(fn, ms, args, false, false);
  window.setInterval = (fn, ms, ...args) => add(fn, ms, args, true, false);
  window.requestAnimationFrame = fn => add(fn, 0, [], false, true);
  window.clearTimeout = window.clearInterval = window.cancelAnimationFrame = remove;
  Object.defineProperty(window, '__kayoLocalClock', {value: Object.freeze({
    pause() {
      if (paused) return;
      paused = true;
      for (const item of entries.values()) {
        disarm(item);
        if (!item.frame) item.left = Math.max(0, item.left - (performance.now() - item.since));
      }
    },
    resume() {
      if (!paused) return;
      paused = false;
      for (const [id, item] of entries) arm(id, item);
    }
  })});
})()
"""
