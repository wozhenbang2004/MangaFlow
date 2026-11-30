package dev.mangaflow.galgame

/** Dedicated maintenance page. Nothing from the game or network runs in this document. */
internal const val GalWebSaveBridge = """
(function () {
  'use strict';
  const mount = kayoSaveMount, storeName = 'FILE_DATA';
  const limit = 24 * 1024 * 1024, maxRows = 4096;
  const api = { state: 'starting', bytes: '', count: 0 };
  window.saveTools = api;
  let db;
  function fail() { api.state = 'failed'; }
  function safe(path) {
    const parts = path.split('/');
    return path.length <= 4096 && parts.length <= 40 && parts.every(p => p && p !== '.' && p !== '..' &&
      !/[\\\u0000-\u001f\u007f]/.test(p));
  }
  function type(mode) { return mode & 61440; }
  function open(writing, run) {
    api.state = 'busy';
    let empty = false;
    const request = writing ? indexedDB.open(mount, 21) : indexedDB.open(mount);
    request.onupgradeneeded = function (event) {
      db = request.result;
      if (!writing) { empty = event.oldVersion === 0; request.transaction.abort(); return; }
      if (event.oldVersion !== 0) { request.transaction.abort(); return; }
      db.createObjectStore(storeName).createIndex('timestamp', 'timestamp', { unique: false });
    };
    request.onerror = function () {
      if (empty) { api.count = 0; api.state = 'empty'; } else fail();
    };
    request.onblocked = fail;
    request.onsuccess = function () {
      db = request.result;
      try {
        if (!db.objectStoreNames.contains(storeName)) throw Error();
        run(db);
      } catch (e) { db.close(); fail(); }
    };
  }
  api.inspect = function (copy) {
    api.bytes = ''; api.count = 0;
    open(false, function (db) {
      const tx = db.transaction(storeName), store = tx.objectStore(storeName);
      tx.onerror = tx.onabort = function () { db.close(); fail(); };
      if (!copy) {
        const items = store.openCursor();
        items.onsuccess = function () {
          const item = items.result;
          if (!item) return;
          if (type(item.value.mode) === 32768) { api.count = 1; return; }
          item.continue();
        };
        tx.oncomplete = function () { db.close(); api.state = api.count ? 'ready' : 'empty'; };
        return;
      }
      const rows = [], cursor = store.openCursor();
      let total = 0, files = 0;
      cursor.onsuccess = function () {
        const item = cursor.result;
        if (!item) return;
        try {
          const entry = item.value, key = item.key;
          if (typeof key !== 'string' || !key.startsWith(mount + '/')) throw Error();
          const path = key.slice(mount.length + 1), mode = entry.mode, date = +entry.timestamp;
          if (!safe(path) || !Number.isSafeInteger(mode) || !Number.isSafeInteger(date) || rows.length >= maxRows) throw Error();
          let data = null;
          if (type(mode) === 32768) {
            files++;
            if (!(entry.contents instanceof Uint8Array)) throw Error();
            total += entry.contents.length;
            if (total > limit) throw Error();
            const parts = [];
            for (let i = 0; i < entry.contents.length; i += 8192) {
              parts.push(String.fromCharCode.apply(null, entry.contents.subarray(i, i + 8192)));
            }
            data = btoa(parts.join(''));
          } else if (type(mode) !== 16384) throw Error();
          rows.push([path, mode, date, data]);
          item.continue();
        } catch (e) { tx.abort(); }
      };
      tx.oncomplete = function () {
        db.close();
        try {
          api.bytes = JSON.stringify(rows).replace(/[^\x20-\x7e]/g, c =>
            '\\u' + c.charCodeAt(0).toString(16).padStart(4, '0'));
          if (api.bytes.length > 40 * 1024 * 1024) throw Error();
          api.count = files;
          api.state = files ? 'ready' : 'empty';
        } catch (e) { fail(); }
      };
    });
  };
  api.restore = function () {
    // The native file is private. Still validate the entire payload before changing this origin.
    const rows = JSON.parse(api.bytes), keys = new Map(), entries = [];
    let total = 0;
    if (!Array.isArray(rows) || !rows.length || rows.length > maxRows) throw Error();
    for (const row of rows) {
      if (!Array.isArray(row) || row.length !== 4) throw Error();
      const [path, mode, date, raw] = row;
      if (typeof path !== 'string' || !safe(path) || keys.has(path) ||
          !Number.isSafeInteger(mode) || !Number.isSafeInteger(date)) throw Error();
      const entry = { mode: mode, timestamp: new Date(date) };
      if (!Number.isFinite(+entry.timestamp)) throw Error();
      if (type(mode) === 32768) {
        if (typeof raw !== 'string') throw Error();
        const binary = atob(raw);
        total += binary.length;
        if (total > limit) throw Error();
        entry.contents = Uint8Array.from(binary, c => c.charCodeAt(0));
      } else if (type(mode) !== 16384 || raw !== null) throw Error();
      keys.set(path, type(mode));
      entries.push([mount + '/' + path, entry]);
    }
    for (const path of keys.keys()) {
      const split = path.lastIndexOf('/');
      if (split >= 0 && keys.get(path.slice(0, split)) !== 16384) throw Error();
    }
    open(true, function (db) {
      const tx = db.transaction(storeName, 'readwrite'), store = tx.objectStore(storeName);
      tx.onerror = tx.onabort = function () { db.close(); fail(); };
      tx.oncomplete = function () { db.close(); api.state = 'restored'; };
      try {
        store.clear();
        for (const [key, entry] of entries) store.put(entry, key);
      } catch (e) { tx.abort(); }
    });
  };
  api.state = 'idle';
})()
"""
