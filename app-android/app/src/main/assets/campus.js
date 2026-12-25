// Read the rendered result page and same-origin frames. No native JS bridge.
(function (kind, inspect) {
    const docs = [];

    function addDocument(doc, path) {
        if (!doc || docs.some(item => item.doc === doc)) return;
        docs.push({doc, path});
        const frames = doc.querySelectorAll ? doc.querySelectorAll("iframe,frame") : [];
        for (let index = 0; index < frames.length; index++) {
            try {
                if (frames[index].contentDocument) addDocument(frames[index].contentDocument, path + ".frame" + index);
            } catch (_) {
                // Cross-origin frames cannot be inspected by the browser sandbox.
            }
        }
    }

    addDocument(document, "top");

    const routes = {
        UPDATE: /\/xskbcx_cx(?:XskbcxIndex|Xsgrkb)\.html$/i,
        GRADES: /\/cjcx_cxXsgrcj\.html$/i,
        EXAMS: /\/kscx_cxXsksxxIndex\.html$/i,
        CREDITS: /\/[a-z0-9_]*(?:pyfa|xfyq|bysh)[a-z0-9_]*\.html$/i
    };
    const match = routes[kind];
    const pageLabels = {
        UPDATE: /个人课表|我的课表|学生课表/i,
        GRADES: /成绩查询|学生成绩/i,
        EXAMS: /考试信息|考试查询/i,
        CREDITS: /培养方案|学分统计|毕业审核/i
    };
    const titleMatches = item => pageLabels[kind]?.test(item.doc.title || "") || false;
    const d = docs.find(item => match && match.test(item.doc.location.pathname)) ||
        docs.find(titleMatches) ||
        docs.slice().sort((a, b) => b.doc.querySelectorAll("td").length - a.doc.querySelectorAll("td").length)[0] ||
        {doc: document, path: "top"};

    function hasVisiblePassword(doc) {
        return Array.from(doc.querySelectorAll('input[type=password]')).some(input => {
            if (input.disabled || input.hidden) return false;
            try { return input.getClientRects().length > 0; } catch (_) { return true; }
        });
    }
    if (docs.some(item => hasVisiblePassword(item.doc))) return {login:true};

    const read = selector => (d.doc.querySelector(selector) || {}).value || "";
    const year = read("#xnm"), season = read("#xqm");
    const term = /^\d{4}$/.test(year) && ["3","12","1","2"].includes(season)
        ? year + "-" + (Number(year) + 1) + " 第" + (["3","1"].includes(season) ? "1":"2") + "学期" : "";

    let student = "";
    for (const item of docs) {
        const id = item.doc.querySelector("#xh_id, #xh, input[name=xh_id]");
        const label = (item.doc.body?.innerText || "").match(/学号\s*[:：]\s*([a-zA-Z0-9_-]{5,32})/);
        student = (id && (id.value || id.textContent.trim())) || (label && label[1]) || student;
    }

    function safeUrl(raw) {
        try {
            const value = new URL(raw);
            for (const key of [...value.searchParams.keys()]) {
                if (/token|ticket|session|password|passwd|secret|code/i.test(key)) value.searchParams.set(key, "[masked]");
            }
            return value.href;
        } catch (_) {
            return raw || "";
        }
    }

    function bookmarkUrl(raw) {
        try {
            const value = new URL(raw);
            for (const key of [...value.searchParams.keys()]) {
                if (!/^(gnmkdm|layout)$/i.test(key)) value.searchParams.delete(key);
            }
            return value.href;
        } catch (_) {
            return "";
        }
    }

    function serviceLinks() {
        const found = {};
        const diagnostics = {anchorCount: 0, routeMatches: {}, labelMatches: {}};
        for (const item of docs) {
            const anchors = item.doc.querySelectorAll ? item.doc.querySelectorAll("a[href]") : [];
            for (const anchor of anchors) {
                diagnostics.anchorCount++;
                try {
                    const value = new URL(anchor.href, item.doc.location.href);
                    if (!/^https?:$/.test(value.protocol)) continue;
                    const routeMatch = Object.keys(routes).find(key => routes[key].test(value.pathname));
                    const labelMatch = Object.keys(pageLabels).find(key => pageLabels[key].test(anchor.innerText || anchor.textContent || ""));
                    if (routeMatch) diagnostics.routeMatches[routeMatch] = (diagnostics.routeMatches[routeMatch] || 0) + 1;
                    if (labelMatch) diagnostics.labelMatches[labelMatch] = (diagnostics.labelMatches[labelMatch] || 0) + 1;
                    const route = routeMatch || labelMatch;
                    if (route && !found[route]) {
                        const url = bookmarkUrl(value.href);
                        if (url) found[route] = url;
                    }
                } catch (_) {
                    // Ignore malformed or non-http links from the portal menu.
                }
            }
        }
        return {links: found, diagnostics};
    }

    function fullHtml(doc) {
        if (!doc.documentElement) return "";
        const clone = doc.documentElement.cloneNode(true);
        clone.querySelectorAll("input").forEach(input => {
            const type = (input.getAttribute("type") || "").toLowerCase();
            const name = input.getAttribute("name") || input.getAttribute("id") || "";
            if (type === "password" || /password|passwd|token|secret/i.test(name)) {
                input.setAttribute("value", "[masked]");
            }
        });
        return clone.outerHTML;
    }

    function cleanedBody(doc) {
        if (!doc.body) return "";
        const body = doc.body.cloneNode(true);
        body.querySelectorAll("script,style,input,textarea,link,iframe,frame,button,noscript,svg,img").forEach(n => n.remove());
        for (const el of body.querySelectorAll("*")) {
            for (const attr of el.getAttributeNames()) {
                if (!["rowspan","colspan","aria-describedby","class","title"].includes(attr)) el.removeAttribute(attr);
            }
        }
        return body.innerHTML;
    }

    function tableInfo(doc) {
        return Array.from(doc.querySelectorAll("table")).map((table, index) => ({
            index,
            html: table.outerHTML,
            rows: Array.from(table.rows || []).map(row => Array.from(row.cells || []).map(cell => cell.innerText || cell.textContent || "")),
            columns: Array.from(table.rows?.[0]?.cells || []).map(cell => cell.innerText || cell.textContent || ""),
            rowCount: table.rows ? table.rows.length : 0
        }));
    }

    function formInfo(doc) {
        return Array.from(doc.forms || []).map((form, index) => ({
            index,
            action: safeUrl(form.action || ""),
            method: form.method || "get",
            fields: Array.from(form.elements || []).map(field => {
                const type = (field.type || field.tagName || "").toLowerCase();
                const name = field.name || field.id || "";
                const sensitive = type === "password" || /password|passwd|token|secret/i.test(name);
                return {name, id: field.id || "", type, value: sensitive ? "[masked]" : (field.value || field.innerText || "")};
            })
        }));
    }

    const page = new URL(d.doc.location.href);
    const discoveredLinks = kind === "LOGIN"
        ? serviceLinks()
        : {links: {}, diagnostics: {anchorCount: 0, routeMatches: {}, labelMatches: {}}};
    const result = {
        student,
        term,
        login: false,
        title: d.doc.title || "",
        routeMatched: Boolean(match && match.test(page.pathname)),
        recognizedByTitle: titleMatches(d),
        url: (match && match.test(page.pathname)) || titleMatches(d) ? (() => {
            const bookmark = new URL(page.origin + page.pathname);
            for (const key of ["gnmkdm", "layout"]) {
                const value = page.searchParams.get(key);
                if (value && /^[a-z0-9_]{1,25}$/i.test(value)) bookmark.searchParams.set(key, value);
            }
            return bookmark.href;
        })() : "",
        total: Number(((d.doc.querySelector(".ui-paging-info,.pagination-info,.bootgrid-footer")?.innerText || "").match(/共\s*([\d,]+)\s*条/)?.[1] || "0").replace(/,/g, "")),
        html: cleanedBody(d.doc),
        links: discoveredLinks.links,
        linkDiagnostics: discoveredLinks.diagnostics
    };

    if (kind === "LOGIN") {
        const ready = student || docs.some(item => /退出登录|安全退出|个人信息|个人课表|我的应用|学生信息|教学评价|成绩查询/.test(item.doc.body?.innerText || ""));
        result.login = !ready;
        return result;
    }

    if (inspect) {
        result.debug = {
            page: {
                url: safeUrl(d.doc.location.href),
                title: d.doc.title || "",
                readyState: d.doc.readyState || "",
                characterSet: d.doc.characterSet || "",
                referrer: safeUrl(d.doc.referrer || "")
            },
            visibleText: d.doc.body?.innerText || "",
            fullHtml: fullHtml(d.doc),
            frames: docs.map(item => ({
                path: item.path,
                url: safeUrl(item.doc.location.href),
                title: item.doc.title || "",
                textLength: (item.doc.body?.innerText || "").length,
                html: fullHtml(item.doc)
            })),
            tables: tableInfo(d.doc),
            forms: formInfo(d.doc),
            resources: typeof performance !== "undefined" && performance.getEntriesByType ?
                performance.getEntriesByType("resource").map(entry => ({name: safeUrl(entry.name), type: entry.initiatorType || "", duration: Math.round(entry.duration || 0)})) : []
        };
        return result;
    }

    if (!result.url || !match?.test(page.pathname) || kind === "CREDITS" || (kind !== "GRADES" && !term)) return result;

    // Query the school's own endpoint with the selected term. The DOM result remains available as a fallback.
    const url = new URL(result.url);
    if (kind === "UPDATE") url.pathname = url.pathname.replace(/xskbcx_cxXskbcxIndex/i, "xskbcx_cxXsgrkb");
    const ticket = "gltu_" + Date.now();
    window[ticket] = null;
    (async () => {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 15000);
        const items = [];
        let expected = 0;
        let failed = false;
        try {
            for (let index = 1; index <= 40; index++) {
                const body = new URLSearchParams({
                    xnm: kind === "GRADES" ? "" : year,
                    xqm: kind === "GRADES" ? "" : season,
                    "queryModel.showCount": "100",
                    "queryModel.currentPage": String(index),
                    "queryModel.sortName": "",
                    "queryModel.sortOrder": "asc",
                    doType: "query"
                });
                const res = await fetch(url, {method: "POST", body, mode: "same-origin", redirect: "error", signal: controller.signal, headers: {"X-Requested-With": "XMLHttpRequest"}});
                if (!res.ok) {
                    failed = true;
                    break;
                }
                const data = await res.json();
                const pageItems = Array.isArray(data.kbList) ? data.kbList : data.items;
                expected = Math.max(expected, Number(data.totalResult) || 0);
                if (!Array.isArray(pageItems) || !pageItems.length) break;
                items.push(...pageItems);
                if ((expected > 0 && items.length >= expected) || (expected === 0 && pageItems.length < 100)) {
                    const payload = Array.isArray(data.kbList)
                        ? {kbList: items, totalResult: expected || items.length}
                        : {items, totalResult: expected || items.length};
                    window[ticket] = {json: JSON.stringify(payload), student: (data.xsxx || {}).XH || (data.xsxx || {}).xh || student};
                    return;
                }
            }
        } catch (_) {
            failed = true;
        } finally {
            clearTimeout(timer);
            if (!window[ticket]) {
                window[ticket] = {incomplete: failed || expected > items.length || items.length > 0};
            }
        }
    })();
    result.ticket = ticket;
    return result;
})
