// Only read rendered results, never forms containing passwords. No native JS bridge.
(function (kind, inspect) {
    const docs = [document];
    for (const frame of document.querySelectorAll("iframe")) {
        try { if (frame.contentDocument) docs.push(frame.contentDocument); } catch (_) {}
    }
    const routes = {
        UPDATE: /\/xskbcx_cx(?:XskbcxIndex|Xsgrkb)\.html$/i,
        GRADES: /\/cjcx_cxXsgrcj\.html$/i,
        EXAMS: /\/kscx_cxXsksxxIndex\.html$/i,
        CREDITS: /\/[a-z0-9_]*(?:pyfa|xfyq|bysh)[a-z0-9_]*\.html$/i
    };
    const match = routes[kind];
    const d = docs.find(doc => match && match.test(doc.location.pathname)) ||
        docs.slice().sort((a,b) => b.querySelectorAll("td").length - a.querySelectorAll("td").length)[0];
    if (docs.some(doc => doc.querySelector('input[type=password]'))) return {login:true};
    const read = selector => (d.querySelector(selector) || {}).value || "";
    const year = read("#xnm"), season = read("#xqm");
    const term = /^\d{4}$/.test(year) && ["3","12","1","2"].includes(season)
        ? year + "-" + (Number(year)+1) + " 第" + (["3","1"].includes(season) ? "1":"2") + "学期" : "";
    let student = "";
    for (const doc of docs) {
        const id = doc.querySelector("#xh_id, #xh, input[name=xh_id]");
        const label = (doc.body?.innerText || "").match(/学号\s*[:：]\s*([a-zA-Z0-9_-]{5,32})/);
        student = (id && (id.value || id.textContent.trim())) || (label && label[1]) || student;
    }
    const page = new URL(d.location.href);
    if (kind === "LOGIN") {
        const ready = student || docs.some(doc => /退出登录|安全退出|个人信息|个人课表|我的应用|学生信息|教学评价|成绩查询/.test(doc.body?.innerText || ""));
        return {student,login:!ready};
    }
    const result = {student,term,login:false};
    if (match && match.test(page.pathname)) {
        const bookmark = new URL(page.origin + page.pathname);
        for (const key of ["gnmkdm","layout"]) {
            const value = page.searchParams.get(key);
            if (value && /^[a-z0-9_]{1,25}$/i.test(value)) bookmark.searchParams.set(key, value);
        }
        result.url = bookmark.href;
    }
    const summary = d.querySelector(".ui-paging-info,.pagination-info,.bootgrid-footer")?.innerText || "";
    result.total = Number((summary.match(/共\s*([\d,]+)\s*条/)?.[1] || "0").replace(/,/g,""));
    const body = d.body.cloneNode(true);
    body.querySelectorAll("script,style,input,textarea,link,iframe,button,noscript,svg,img").forEach(n => n.remove());
    for (const el of body.querySelectorAll("*")) {
        for (const attr of el.getAttributeNames()) {
            if (!["rowspan","colspan","aria-describedby","class","title"].includes(attr)) el.removeAttribute(attr);
        }
    }
    result.html = body.innerHTML;
    if (inspect || !result.url || kind === "CREDITS" || (kind !== "GRADES" && !term)) return result;
    // Reuse the selected term and this school's own query page. No login automation.
    const url = new URL(result.url);
    if (kind === "UPDATE") url.pathname = url.pathname.replace(/xskbcx_cxXskbcxIndex/i,"xskbcx_cxXsgrkb");
    const ticket = "gltu_" + Date.now();
    window[ticket] = null;
    (async () => {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 15000);
        const items = [];
        let expected = 0;
        try {
            for (let index=1; index<=40; index++) {
                const body = new URLSearchParams({
                    xnm:kind === "GRADES" ? "" : year, xqm:kind === "GRADES" ? "" : season,
                    "queryModel.showCount":"100","queryModel.currentPage":String(index),
                    "queryModel.sortName":"","queryModel.sortOrder":"asc","doType":"query"
                });
                const res = await fetch(url, {method:"POST", body, mode:"same-origin",
                    redirect:"error", signal:controller.signal, headers:{"X-Requested-With":"XMLHttpRequest"}});
                if (!res.ok) break;
                const data = await res.json();
                if (Array.isArray(data.kbList) && data.kbList.length) {
                    const user = data.xsxx || {};
                    window[ticket] = {json:JSON.stringify({kbList:data.kbList}),student:user.XH || user.xh || student};
                    return;
                }
                expected = Math.max(expected, Number(data.totalResult) || 0);
                if (!Array.isArray(data.items) || !data.items.length) break;
                items.push(...data.items);
                if (items.length >= (expected || items.length)) {
                    window[ticket] = {json:JSON.stringify({items,totalResult:expected})};
                    return;
                }
            }
        } catch (_) {
            // The existing page remains available to the HTML reader.
        } finally {
            clearTimeout(timer);
            if (!window[ticket]) window[ticket] = {incomplete:expected > items.length || items.length > 0};
        }
    })();
    result.ticket = ticket;
    return result;
})
