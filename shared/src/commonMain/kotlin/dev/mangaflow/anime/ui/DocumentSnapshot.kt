package dev.mangaflow.anime.ui

import dev.mangaflow.anime.cloud.*

// Both WebViews read only rendered text and anchors in the current document. The platform checks
// the page URL first, and the index independently validates every result before keeping it.
internal val documentSnapshotScript = documentSnapshot(false)
internal val automaticDocumentSnapshotScript = documentSnapshot(true)

private fun documentSnapshot(automatic: Boolean) = """
    (function () {
        const links = [], seen = new Map();
        const hosts = new Set([${documentShareHosts.joinToString(",") { "'$it'" }}]);
        const address = new RegExp(String.raw`$DOCUMENT_ADDRESS`, 'ig');
        const season = new RegExp(String.raw`$DOCUMENT_SEASON`);
        const code = new RegExp(String.raw`$DOCUMENT_CODE`);
        const generic = new RegExp(String.raw`$DOCUMENT_GENERIC`);
        let section = '', previous = '', block, anchor, line = '', refs = [], last;
        let budget = 360000, rowElement = null, rowTitle = '', truncated = false;
        function title(value) {
            const name = value.replace(address, '').replace(code, '').replace(/\s+/g,' ')
                .replace(/^[✨\s,，:：]+|[\s,，:：]+$/g, '').slice(0,150);
            return generic.test(name) ? '' : name;
        }
        function collect(name, url, password) {
            if (url.length > 4096) return;
            if (links.length >= $DOCUMENT_LINK_LIMIT || budget <= 0) { truncated = true; return; }
            const host = /^https:\/\/([a-z0-9.-]+)(?::443)?[/?#]/i.exec(url);
            if (!host || !hosts.has(host[1].toLowerCase())) return;
            const key = url + '\n' + name;
            let row = seen.get(key);
            if (!row) {
                row = [name, url, section, password];
                budget -= JSON.stringify(row).length;
                if (budget < 0) { truncated = true; return; }
                links.push(row);
                seen.set(key, row);
            } else if (!row[3]) row[3] = password;
            last = row;
        }
        function flush() {
            const heading = season.exec(line), pass = code.exec(line);
            if (heading) section = heading[1] + '年' + Number(heading[2]) + '月';
            const label = title(line);
            for (const url of line.replace(code, ' ').match(address) || []) refs.push(['', url]);
            // Keep a table heading across multiple provider cells, but never across rows.
            // A code in the next cell belongs only to the preceding unambiguous link.
            const cellCode = rowElement && last && !refs.length && /^\s*([a-zA-Z0-9]{4,8})\s*$/.exec(line);
            if (rowElement && !rowTitle && label && !heading && !cellCode && !/^[#序号\d.、 -]+$/.test(label))
                rowTitle = label;
            if (rowElement && !rowTitle && refs.length && refs[0][0]) rowTitle = refs[0][0];
            if (!refs.length && last && !last[3] && (pass || cellCode)) last[3] = (pass || cellCode)[1];
            last = null;
            for (const ref of refs) {
                const name = rowTitle || ref[0] || label || previous;
                collect(name, ref[1], pass && refs.length === 1 ? pass[1] : '');
            }
            if (refs.length !== 1) last = null;
            previous = refs.length || heading ? '' : label;
            line = '';
            refs = [];
        }
        if (document.body) {
            const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
            let node, count = 0;
            while (count++ < 80000 && budget > 0 && links.length < $DOCUMENT_LINK_LIMIT && (node = walker.nextNode())) {
                const e = node.parentElement;
                if (!e || e.closest('script,style,form,button,textarea,nav,aside,[hidden],[aria-hidden="true"]') || !node.data.trim()) continue;
                if (!e.getClientRects().length || getComputedStyle(e).visibility !== 'visible') continue;
                if (e.checkVisibility && !e.checkVisibility({checkOpacity:true})) continue;
                if ($automatic && window.innerHeight > 0) {
                    const rect = e.getBoundingClientRect();
                    // Overlap adjacent windows. Static tables can exceed one snapshot even without virtualisation.
                    if (rect.bottom < -window.innerHeight || rect.top > 2 * window.innerHeight) continue;
                }
                const row = e.closest('tr,[role="row"]');
                const cell = row && e.closest('td,th,[role="cell"],[role="gridcell"],[role="rowheader"]');
                const next = cell || e.closest('p,div,td,th,li,h1,h2,h3,h4,h5,h6') || e;
                if (next !== block || row !== rowElement) {
                    flush();
                    if (row !== rowElement) {
                        rowTitle = ''; previous = ''; last = null; rowElement = row;
                    }
                    block = next;
                }
                const a = e.closest('a[href]');
                if (a && a.protocol === 'https:' && hosts.has(a.hostname)) {
                    if (a !== anchor) {
                        refs.push([title(a.innerText), a.href]);
                    }
                    anchor = a;
                } else if (line.length < 8192) {
                    line += node.data.slice(0,8192 - line.length);
                }
            }
            flush();
            truncated = truncated || count > 80000 || budget <= 0 || links.length >= $DOCUMENT_LINK_LIMIT;
        }
        return JSON.stringify({title:document.title.slice(0,120),links:links,truncated:truncated});
    })()
""".trimIndent()

// Long catalogues mount paragraphs as their reading area scrolls. Step through that area only.
internal val documentAdvanceScript = """
    (function () {
        const root = document.scrollingElement;
        if (!root) return false;
        let target = root, best = 0;
        for (const e of document.querySelectorAll('main, article, section, div')) {
            if (e.clientHeight < 200 || e.clientWidth < window.innerWidth * .48 ||
                e.scrollHeight < e.clientHeight + 96 || e.closest('nav,aside,[hidden],[aria-hidden="true"]')) continue;
            const overflow = getComputedStyle(e).overflowY;
            if (overflow !== 'auto' && overflow !== 'scroll') continue;
            const score = e.clientHeight * e.clientWidth;
            if (score > best) { best = score; target = e; }
        }
        const start = target.scrollTop;
        if (target.scrollHeight - target.clientHeight - start <= 2) return false;
        target.scrollTop = Math.min(target.scrollHeight - target.clientHeight,
            start + Math.max(180, Math.floor(target.clientHeight * .75)));
        return Math.abs(target.scrollTop - start) > 1;
    })()
""".trimIndent()
