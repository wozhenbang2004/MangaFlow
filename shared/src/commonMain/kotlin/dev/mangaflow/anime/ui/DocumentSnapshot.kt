package dev.mangaflow.anime.ui

import dev.mangaflow.anime.cloud.*

// Only inspect rendered text and link markup, never an editor's internal model. A frame
// may render this page, but an embedded second document does not belong to its index.
private val documentViews = """
    const views = [document];
    let isolated = false;
    for (const frame of document.querySelectorAll('iframe')) {
        if (frame.clientWidth < 240 || frame.clientHeight < 160 ||
            frame.closest('nav,aside,[hidden],[aria-hidden="true"]') ||
            getComputedStyle(frame).visibility !== 'visible') continue;
        try {
            const inner = frame.contentDocument;
            if (inner && inner.body && (inner.URL === 'about:blank' || inner.URL === 'about:srcdoc' ||
                (inner.location.origin === location.origin && inner.location.pathname === location.pathname))) {
                views.push(inner);
            } else isolated = true;
        } catch (_) { isolated = true; }
    }
""".trimIndent()

internal val documentSnapshotScript = documentSnapshot(false)
internal val automaticDocumentSnapshotScript = documentSnapshot(true)

private fun documentSnapshot(automatic: Boolean) = """
    (function () {
        $documentViews
        const links = [], seen = new Map();
        const hosts = new Set([${documentCaptureHosts.joinToString(",") { "'$it'" }}]);
        const address = new RegExp(String.raw`$DOCUMENT_ADDRESS`, 'ig');
        const season = new RegExp(String.raw`$DOCUMENT_SEASON`);
        const code = new RegExp(String.raw`$DOCUMENT_CODE`);
        const generic = new RegExp(String.raw`$DOCUMENT_GENERIC`, 'i');
        const anchor = 'a[href],[role="link"][data-href],[role="link"][data-url]';
        let budget = 360000, truncated = false, canvas = false;
        function title(value) {
            const name = value.replace(address, '').replace(code, '').replace(/\s+/g,' ')
                .replace(/^[✨\s,，:：]+|[\s,，:：]+$/g, '').slice(0,150);
            return generic.test(name) ? '' : name;
        }
        function supported(url) {
            if (!url || url.length > 4096) return false;
            const host = /^https:\/\/([a-z0-9.-]+)(?::443)?[/?#]/i.exec(url);
            return host && hosts.has(host[1].toLowerCase());
        }
        function collect(row) {
            const key = row[1] + '\n' + row[0];
            const old = seen.get(key);
            if (old) {
                if (!old[3]) old[3] = row[3];
                return old;
            }
            if (links.length >= $DOCUMENT_LINK_LIMIT) { truncated = true; return; }
            budget -= JSON.stringify(row).length;
            if (budget < 0) { truncated = true; return; }
            links.push(row);
            seen.set(key, row);
            return row;
        }
        function read(doc) {
            const win = doc.defaultView;
            if (!doc.body || !win) return;
            let section = '', previous = '', block, line = '', refs = [], last;
            let rowElement = null, rowTitle = '', pending = [];
            function endRow() {
                // A title can be in a cell after the share or on the first share itself.
                // Adjacent cells can be different shows with independent seasons.
                // An actual linked title outranks a shared caption or a neighbouring cell.
                const captions = new Set(pending.map(item => item[0]).filter(Boolean));
                const common = rowTitle || (captions.size === 1 ? captions.values().next().value : '');
                for (const item of pending) {
                    if (!item[0]) item[0] = common;
                    collect(item);
                }
                rowTitle = ''; previous = ''; last = null; pending = [];
            }
            function flush() {
                if (!line && !refs.length) return;
                const heading = season.exec(line), pass = code.exec(line);
                if (heading) section = heading[1] + '年' + Number(heading[2]) + '月';
                // Text shares can have one access code per URL, unlike a single code
                // following a table cell. Never attach the first code to every share.
                let hit, previousText;
                address.lastIndex = 0;
                while ((hit = address.exec(line))) {
                    if (previousText) {
                        const after = code.exec(line.slice(previousText.end, hit.index));
                        if (after) previousText.row[3] = after[1];
                    }
                    previousText = null;
                    if (!supported(hit[0])) continue;
                    const entry = ['',hit[0],section,''];
                    refs.push(entry);
                    previousText = {row:entry, end:address.lastIndex};
                }
                if (previousText) {
                    const after = code.exec(line.slice(previousText.end));
                    if (after) previousText.row[3] = after[1];
                }
                const label = title(line);
                const cellCode = rowElement && last && !refs.length && /^\s*([a-zA-Z0-9]{4,8})\s*$/.exec(line);
                if (!refs.length && last && !last[3] && (pass || cellCode)) last[3] = (pass || cellCode)[1];
                last = null;
                if (rowElement && !rowTitle && label && !heading && !cellCode &&
                    !/^(?:[#序号\d.、 -]+|(?:19|20)\d\d年(?:\d{1,2}月)?|(?:完结|连载中|更新至)?\s*\d+集|(?:1080|720|2160)p|4k)$/i.test(label))
                    rowTitle = label;
                if (refs.length === 1 && pass && !refs[0][3]) refs[0][3] = pass[1];
                for (const ref of refs) {
                    ref[0] = ref[0] || label || (rowElement ? '' : previous);
                    if (rowElement) {
                        pending.push(ref);
                        last = ref;
                    } else last = collect(ref);
                }
                if (refs.length !== 1) last = null;
                previous = heading ? '' : label || (refs.length ? previous : '');
                line = '';
                refs = [];
            }
            // Include icon-only hyperlinks and <br> boundaries. A text-only walker drops
            // an entire column of icon links and joins adjacent works into one title.
            const walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT);
            const handled = new Set();
            let node, count = 0;
            while (count++ < 160000 && budget > 0 && links.length < $DOCUMENT_LINK_LIMIT && (node = walker.nextNode())) {
                const text = node.nodeType === Node.TEXT_NODE;
                if (text && !node.data.trim()) continue;
                const e = text ? node.parentElement : node;
                if (!e || (!text && e.tagName !== 'BR' && e.tagName !== 'CANVAS' && !e.matches(anchor))) continue;
                if ($automatic && win.innerHeight > 0) {
                    const rect = e.getBoundingClientRect();
                    if (rect.bottom < -win.innerHeight || rect.top > 2 * win.innerHeight) continue;
                }
                if (text && handled.has(e.closest(anchor))) continue;
                if (e.closest('script,style,form,button,textarea,nav,aside,[hidden],[aria-hidden="true"]')) continue;
                if (!e.getClientRects().length || win.getComputedStyle(e).visibility !== 'visible') continue;
                if (e.checkVisibility && !e.checkVisibility({checkOpacity:true})) continue;
                if (e.tagName === 'CANVAS') {
                    if (e.clientWidth >= 240 && e.clientHeight >= 140) canvas = true;
                    continue;
                }
                if (e.tagName === 'BR') { flush(); continue; }
                const row = e.closest('tr,[role="row"]');
                const cell = row && e.closest('td,th,[role="cell"],[role="gridcell"],[role="rowheader"]');
                const next = cell || e.closest('p,div,td,th,li,h1,h2,h3,h4,h5,h6') || e;
                if (next !== block || row !== rowElement) {
                    flush();
                    if (row !== rowElement) { endRow(); rowElement = row; }
                    block = next;
                }
                if (!text) {
                    const href = e.href || e.getAttribute('data-href') || e.getAttribute('data-url');
                    if (typeof href !== 'string' || !supported(href)) continue;
                    const caption = e.innerText || e.getAttribute('aria-label') || e.title || '';
                    refs.push([title(caption), href, section, '']);
                    handled.add(e);
                } else if (line.length < 8192) {
                    line += node.data.slice(0,8192 - line.length).replace(/[\u200B\uFEFF]/g, '');
                }
            }
            flush();
            endRow();
            truncated = truncated || count > 160000 || budget <= 0 || links.length >= $DOCUMENT_LINK_LIMIT;
        }
        for (const doc of views) read(doc);
        return JSON.stringify({title:document.title.slice(0,120),links:links,truncated:truncated,
            canvas:canvas, isolated:isolated});
    })()
""".trimIndent()

// Scroll the same surfaces that supplied the snapshot, including a virtual grid
// nested in the page shell. A wide but short wrapper should not win over the editor.
internal val documentAdvanceScript = """
    (function () {
        $documentViews
        function advance(doc) {
            const root = doc.scrollingElement, win = doc.defaultView;
            if (!root || !win) return false;
            let target = root, best = 0;
            for (const e of doc.querySelectorAll('main,article,section,div,[role="grid"],[role="table"]')) {
                if (e.clientHeight < 160 || e.clientWidth < win.innerWidth * .35 ||
                    e.scrollHeight < e.clientHeight + 32 || e.closest('nav,aside,[hidden],[aria-hidden="true"]')) continue;
                const style = win.getComputedStyle(e);
                if (style.visibility !== 'visible' || !/^(auto|scroll|overlay)$/.test(style.overflowY)) continue;
                const score = e.clientHeight * e.clientWidth * Math.log(1 + e.scrollHeight / e.clientHeight);
                if (score > best) { best = score; target = e; }
            }
            const start = target.scrollTop;
            if (target.scrollHeight - target.clientHeight - start <= 2) return false;
            // The snapshot includes one screen of overscan. A mounted table often
            // extends beyond the viewport; use that extra distance only through rows
            // already present, leaving overlap at a virtualised block boundary.
            const top = target === root ? 0 : target.getBoundingClientRect().top;
            const limit = Math.min(top + target.clientHeight * 1.65, win.innerHeight * 2);
            let through = top + target.clientHeight * .8;
            for (const table of target.querySelectorAll('table,[role="table"]')) {
                const rect = table.getBoundingClientRect();
                if (rect.top > through || rect.bottom <= through || rect.width < target.clientWidth * .25) continue;
                const tail = table.querySelector('tr:last-child,[role="row"]:last-child');
                if (tail) through = Math.max(through, Math.min(limit, tail.getBoundingClientRect().top) - 88);
            }
            target.scrollTop = Math.min(target.scrollHeight - target.clientHeight,
                start + Math.max(120, Math.floor(through - top)));
            return Math.abs(target.scrollTop - start) > 1;
        }
        let moved = false;
        for (const doc of views) moved = advance(doc) || moved;
        return moved;
    })()
""".trimIndent()
