package dev.mangaflow.anime.ui

import dev.mangaflow.anime.cloud.*

// Both WebViews read only rendered text and anchors in the current document. The platform checks
// the page URL first, and the index independently validates every result before keeping it.
internal val documentSnapshotScript = """
    (function () {
        const links = [], seen = new Map();
        const hosts = new Set([${documentShareHosts.joinToString(",") { "'$it'" }}]);
        const address = new RegExp(String.raw`$DOCUMENT_ADDRESS`, 'ig');
        const season = new RegExp(String.raw`$DOCUMENT_SEASON`);
        const code = new RegExp(String.raw`$DOCUMENT_CODE`);
        const generic = new RegExp(String.raw`$DOCUMENT_GENERIC`);
        let section = '', previous = '', block, anchor, line = '', refs = [], last;
        let budget = 360000;
        function title(value) {
            const name = value.replace(address, '').replace(code, '').replace(/\s+/g,' ')
                .replace(/^[✨\s,，:：]+|[\s,，:：]+$/g, '').slice(0,150);
            return generic.test(name) ? '' : name;
        }
        function collect(name, url, password) {
            if (url.length > 4096 || links.length >= $DOCUMENT_LINK_LIMIT || budget <= 0) return;
            const host = /^https:\/\/([a-z0-9.-]+)(?::443)?[/?#]/i.exec(url);
            if (!host || !hosts.has(host[1].toLowerCase())) return;
            const key = url + '\n' + name;
            let row = seen.get(key);
            if (!row) {
                row = [name, url, section, password];
                budget -= JSON.stringify(row).length;
                if (budget < 0) return;
                links.push(row);
                seen.set(key, row);
            } else if (!row[3]) row[3] = password;
            last = row;
        }
        function flush() {
            const heading = season.exec(line), pass = code.exec(line);
            if (heading) section = heading[1] + '年' + Number(heading[2]) + '月';
            const label = title(line);
            for (const url of line.match(address) || []) refs.push(['', url]);
            if (!refs.length && pass && last && !last[3]) last[3] = pass[1];
            last = null;
            for (const ref of refs) {
                collect(ref[0] || label || previous, ref[1], pass && refs.length === 1 ? pass[1] : '');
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
                const next = e.closest('p,div,td,th,li,h1,h2,h3,h4,h5,h6') || e;
                if (next !== block) { flush(); block = next; }
                const a = e.closest('a[href]');
                if (a && a.protocol === 'https:' && hosts.has(a.hostname)) {
                    if (a !== anchor) {
                        refs.push([title(a.innerText), a.href]);
                    }
                    anchor = a;
                } else if (line.length < 8192) {
                    line += node.data.slice(0,8192);
                }
            }
            flush();
        }
        return JSON.stringify({title:document.title.slice(0,120),links:links});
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
