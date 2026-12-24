(function () {
    if (window.__gltuBrowserRecorder) return window.__gltuBrowserRecorder;

    const state = {
        clicks: [],
        mutationVersion: 0,
        lastPolledMutation: 0,
        installed: false,
        snapshot: null,
        poll: null
    };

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

    function frameDocuments() {
        const found = [];
        function visit(doc, path) {
            if (!doc || found.some(item => item.doc === doc)) return;
            found.push({doc, path});
            const frames = doc.querySelectorAll ? doc.querySelectorAll("iframe,frame") : [];
            for (let index = 0; index < frames.length; index++) {
                try {
                    if (frames[index].contentDocument) visit(frames[index].contentDocument, path + ".frame" + index);
                } catch (_) {}
            }
        }
        visit(document, "top");
        return found;
    }

    function tableInfo(doc) {
        return Array.from(doc.querySelectorAll("table")).map((table, index) => {
            const classes = typeof table.className === "string" ? table.className : "";
            const text = table.innerText || table.textContent || "";
            const relevant = /kbgrid/i.test(table.id) || /timetable/i.test(classes) ||
                (text.includes("星期") && text.includes("节次") && text.includes("周"));
            let html = "";
            if (relevant) {
                const clone = table.cloneNode(true);
                Array.from(clone.rows || []).slice(24).forEach(row => row.remove());
                html = clone.outerHTML.slice(0, 24000);
            }
            return {
                index,
                id: table.id || "",
                class: classes,
                html,
                rowCount: table.rows ? table.rows.length : 0,
                columns: Array.from(table.rows?.[0]?.cells || []).map(cell => cell.innerText || cell.textContent || "")
            };
        });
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

    function snapshot(reason) {
        const docs = frameDocuments();
        const main = docs[0] || {doc: document, path: "top"};
        return {
            reason: reason || "manual",
            capturedAt: new Date().toISOString(),
            page: {
                url: safeUrl(main.doc.location.href),
                title: main.doc.title || "",
                readyState: main.doc.readyState || "",
                referrer: safeUrl(main.doc.referrer || ""),
                characterSet: main.doc.characterSet || ""
            },
            visibleTextLength: (main.doc.body?.innerText || "").length,
            frames: docs.map(item => ({
                path: item.path,
                url: safeUrl(item.doc.location.href),
                title: item.doc.title || "",
                readyState: item.doc.readyState || "",
                tableCount: item.doc.querySelectorAll("table").length
            })),
            tables: docs.flatMap(item => tableInfo(item.doc).map(table => ({...table, framePath: item.path}))),
            forms: formInfo(main.doc),
            resources: typeof performance !== "undefined" && performance.getEntriesByType ?
                performance.getEntriesByType("resource").map(entry => ({
                    name: safeUrl(entry.name),
                    type: entry.initiatorType || "",
                    duration: Math.round(entry.duration || 0)
                })) : []
        };
    }

    function targetInfo(target) {
        const element = target && target.nodeType === 1 ? target : target?.parentElement;
        if (!element) return {};
        const attrs = {};
        for (const attr of Array.from(element.attributes || [])) {
            attrs[attr.name] = /token|password|passwd|secret|cookie/i.test(attr.name) ? "[masked]" : attr.value;
        }
        return {
            tag: element.tagName || "",
            id: element.id || "",
            classes: element.className || "",
            text: (element.innerText || element.textContent || "").trim().slice(0, 1000),
            attributes: attrs
        };
    }

    function installDocument(doc) {
        if (!doc || doc.__gltuRecorderInstalled) return;
        doc.__gltuRecorderInstalled = true;
        doc.addEventListener("click", event => {
            state.clicks.push({
                at: new Date().toISOString(),
                url: safeUrl(doc.location.href),
                x: event.clientX,
                y: event.clientY,
                target: targetInfo(event.target)
            });
        }, true);
        new MutationObserver(records => {
            if (records.length) state.mutationVersion++;
        }).observe(doc.documentElement || doc, {subtree: true, childList: true, attributes: true, characterData: true});
        const frames = doc.querySelectorAll ? doc.querySelectorAll("iframe,frame") : [];
        for (const frame of frames) {
            try { if (frame.contentDocument) installDocument(frame.contentDocument); } catch (_) {}
        }
    }

    installDocument(document);

    state.snapshot = snapshot;
    state.poll = () => {
        const clicks = state.clicks.splice(0, state.clicks.length);
        const changed = state.mutationVersion !== state.lastPolledMutation;
        state.lastPolledMutation = state.mutationVersion;
        return {clicks, changed, mutationVersion: state.mutationVersion, url: safeUrl(location.href), title: document.title || ""};
    };
    state.installed = true;
    window.__gltuBrowserRecorder = state;
    return state;
})()
