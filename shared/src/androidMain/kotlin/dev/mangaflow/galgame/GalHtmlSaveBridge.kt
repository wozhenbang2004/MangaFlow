package dev.mangaflow.galgame

/** Runs in a separate, network-blocked document at the game's origin. MV and Tyrano use DOM
 * storage. MZ's default localForage store holds compressed strings or bytes. Other plugin
 * databases remain owned by the game and must never be cleared or reported as backed up. */
internal const val GalHtmlSaveBridge = """
(() => {
  'use strict';
  const api = window.saveTools = { state: 'idle', bytes: '', count: 0 };
  const max = 24 * 1024 * 1024, maxRows = 4096, name = 'localforage', store = 'keyvaluepairs';
  const compact = value => JSON.stringify(value).replace(/[^\x20-\x7e]/g,
    char => '\\u' + char.charCodeAt(0).toString(16).padStart(4, '0'));
  function open(create) {
    return new Promise((resolve, reject) => {
      const request = indexedDB.open(name);
      let missing = false;
      request.onblocked = reject;
      request.onerror = () => missing ? resolve(null) : reject(request.error);
      request.onupgradeneeded = event => {
        if (!create) { missing = event.oldVersion === 0; request.transaction.abort(); return; }
        request.result.createObjectStore(store);
      };
      request.onsuccess = () => {
        const db = request.result;
        const stores = Array.from(db.objectStoreNames);
        if (!stores.includes(store) || stores.some(s => s !== store && s !== 'local-forage-detect-blob-support')) {
          db.close(); reject(Error('Unsupported store'));
        } else resolve(db);
      };
    });
  }
  async function valueOf(value) {
    if (typeof value === 'string') return ['text', value];
    const blob = value instanceof Blob, buffer = value instanceof ArrayBuffer;
    if (!blob && !buffer && !(value instanceof Uint8Array)) throw Error('Unsupported plugin value');
    if ((blob ? value.size : value.byteLength) > max) throw Error('Large value');
    const raw = blob ? new Uint8Array(await value.arrayBuffer()) : buffer ? new Uint8Array(value) : value;
    const strings = [];
    for (let i = 0; i < raw.length; i += 8192)
      strings.push(String.fromCharCode.apply(null, raw.subarray(i, i + 8192)));
    return [blob ? 'blob' : buffer ? 'buffer' : 'bytes', btoa(strings.join('')), blob ? value.type : ''];
  }
  function decode(row) {
    if (!Array.isArray(row) || typeof row[1] !== 'string') throw Error();
    if (row[0] === 'text') return row[1];
    if (!['blob', 'buffer', 'bytes'].includes(row[0])) throw Error();
    const bytes = Uint8Array.from(atob(row[1]), c => c.charCodeAt(0));
    if (row[0] === 'buffer') return bytes.buffer;
    if (row[0] === 'blob') return new Blob([bytes], {type: row[2] || ''});
    return bytes;
  }
  async function collect(copy) {
    if (typeof indexedDB.databases === 'function' &&
        (await indexedDB.databases()).some(d => d.name !== name)) throw Error('Custom database');
    const dom = [];
    let total = 0;
    const count = localStorage.length;
    if (count > maxRows) throw Error();
    for (let i = 0; i < count; ++i) {
      const k = localStorage.key(i), v = localStorage.getItem(k);
      if (k == null || v == null) throw Error();
      total += k.length + v.length;
      if (total > max) throw Error();
      if (copy) dom.push([k, v]);
    }
    const db = await open(false);
    const pending = [];
    let number = count;
    if (db) try {
      await new Promise((resolve, reject) => {
        const tx = db.transaction(store), query = tx.objectStore(store).openCursor();
        tx.onerror = tx.onabort = reject;
        tx.oncomplete = resolve;
        query.onsuccess = () => {
          const item = query.result;
          if (!item) return;
          try {
            const k = item.key, v = item.value;
            if (typeof k !== 'string') throw Error();
            total += k.length + (typeof v === 'string' ? v.length : v instanceof Blob ? v.size : v.byteLength);
            if (!Number.isFinite(total) || total > max || ++number > maxRows) throw Error();
            if (copy) pending.push([k, v]);
            item.continue();
          } catch (e) { tx.abort(); }
        };
      });
    } finally { db.close(); }
    api.count = number;
    if (copy && number) {
      const values = [];
      for (const [k,v] of pending) values.push([k, await valueOf(v)]);
      dom.sort((a,b) => a[0] < b[0] ? -1 : a[0] === b[0] ? 0 : 1);
      api.bytes = compact([dom, values]);
      if (api.bytes.length > 40 * 1024 * 1024) throw Error();
    }
    api.state = number ? 'ready' : 'empty';
  }
  api.inspect = copy => {
    api.state = 'busy'; api.count = 0; api.bytes = '';
    collect(copy).catch(() => { api.state = 'failed'; });
  };
  async function restore() {
    if (localStorage.length) throw Error('Existing DOM saves');
    const [dom, values] = JSON.parse(api.bytes);
    if (!Array.isArray(dom) || !Array.isArray(values) || dom.length + values.length > maxRows) throw Error();
    const keys = new Set();
    for (const [k,v] of dom) {
      if (typeof k !== 'string' || typeof v !== 'string' || keys.has(k)) throw Error();
      keys.add(k);
    }
    keys.clear();
    const entries = values.map(([k,v]) => {
      if (typeof k !== 'string' || keys.has(k)) throw Error();
      keys.add(k); return [k, decode(v)];
    });
    const applied = [];
    let db;
    try {
      if (entries.length) db = await open(true);
      for (const [k,v] of dom) { localStorage.setItem(k,v); applied.push(k); }
      if (db) {
        await new Promise((resolve, reject) => {
          const tx = db.transaction(store, 'readwrite'), output = tx.objectStore(store);
          tx.oncomplete = resolve; tx.onerror = tx.onabort = reject;
          const check = output.count();
          check.onsuccess = () => {
            if (check.result) { tx.abort(); return; }
            try { for (const [k,v] of entries) output.add(v,k); } catch (e) { tx.abort(); }
          };
        });
      }
      api.state = 'restored';
    } catch (e) {
      for (const k of applied) localStorage.removeItem(k);
      throw e;
    } finally { if (db) db.close(); }
  }
  api.restore = () => { api.state = 'busy'; restore().catch(() => { api.state = 'failed'; }); };
})()
"""
