// Run with node --test app/src/test/js/campus.test.cjs from app-android.
const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const script = readFileSync(join(__dirname, '../../main/assets/campus.js'), 'utf8');

function run(kind, inspect, response, login = false) {
    const calls = [];
    const window = {};
    const location = new URL('https://v.gltu.edu.cn/portal/cjcx_cxXsgrcj.html?gnmkdm=N1&token=sensitive');
    const document = {
        location, querySelectorAll: key => login && key.includes('password') ? [{disabled:false,hidden:false,getClientRects:() => [{}]}] : [],
        querySelector: key => login && key.includes('password') ? {} : null,
        body: { innerText: '', cloneNode: () => ({ innerHTML: '<table></table>', querySelectorAll: () => [] }) }
    };
    const fetch = async (url, options) => {
        calls.push([url, options]);
        return { ok: true, json: async () => response(calls.length) };
    };
    const read = vm.runInNewContext(script, {document, window, URL, URLSearchParams, fetch, AbortController, setTimeout, clearTimeout});
    return { page: read(kind, inspect), calls, window };
}

test('inspection and login pages never issue requests', () => {
    const inspected = run('GRADES', true);
    assert.equal(inspected.calls.length, 0);
    assert.equal(inspected.page.url, 'https://v.gltu.edu.cn/portal/cjcx_cxXsgrcj.html?gnmkdm=N1');
    const login = run('GRADES', false, undefined, true);
    assert.equal(login.page.login, true);
    assert.equal(login.calls.length, 0);
});

test('inspection returns complete page metadata and raw DOM without requests', () => {
    const location = new URL('https://v.gltu.edu.cn/teaching/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N1');
    const clone = () => ({
        querySelectorAll: () => [],
        innerHTML: '<div>course</div>',
        outerHTML: '<html><body><div>course</div></body></html>'
    });
    const document = {
        location,
        title: '课表',
        readyState: 'complete',
        characterSet: 'UTF-8',
        referrer: '',
        querySelectorAll: () => [],
        querySelector: () => null,
        forms: [],
        documentElement: {cloneNode: clone},
        body: {innerText: '课表内容', cloneNode: clone}
    };
    const window = {};
    const read = vm.runInNewContext(script, {
        document, window, URL, URLSearchParams, performance: {getEntriesByType: () => []}
    });
    const page = read('UPDATE', true);
    assert.equal(page.debug.page.title, '课表');
    assert.equal(page.debug.page.readyState, 'complete');
    assert.match(page.debug.fullHtml, /course/);
    assert.equal(page.debug.frames.length, 1);
});

test('login snapshot discovers known service links and strips unrelated query values', () => {
    const location = new URL('https://v.gltu.edu.cn/index.html');
    const anchors = [
        {href: 'https://v.gltu.edu.cn/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&ticket=private'},
        {href: 'https://v.gltu.edu.cn/cjcx/cjcx_cxXsgrcj.html?gnmkdm=N305005'},
        {href: 'https://v.gltu.edu.cn/kscx/kscx_cxXsksxxIndex.html?gnmkdm=N358105'},
        {href: 'https://v.gltu.edu.cn/pyfa/pyfa.html?layout=main&token=private'}
    ];
    const document = {
        location,
        querySelectorAll: selector => selector === 'a[href]' ? anchors : [],
        querySelector: () => null,
        body: {innerText: '退出登录', cloneNode: () => ({innerHTML: '', querySelectorAll: () => []})}
    };
    const read = vm.runInNewContext(script, {document, window: {}, URL, URLSearchParams});
    const page = read('LOGIN', false);
    assert.equal(page.login, false);
    assert.equal(page.links.UPDATE, 'https://v.gltu.edu.cn/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151');
    assert.equal(page.links.GRADES, 'https://v.gltu.edu.cn/cjcx/cjcx_cxXsgrcj.html?gnmkdm=N305005');
    assert.equal(page.links.EXAMS, 'https://v.gltu.edu.cn/kscx/kscx_cxXsksxxIndex.html?gnmkdm=N358105');
    assert.equal(page.links.CREDITS, 'https://v.gltu.edu.cn/pyfa/pyfa.html?layout=main');
    assert.equal(page.linkDiagnostics.routeMatches.UPDATE, 1);
    assert.equal(page.linkDiagnostics.labelMatches.UPDATE, undefined);
});

test('login snapshot recognizes a timetable menu label when its route name changes', () => {
    const location = new URL('https://v.gltu.edu.cn/index.html');
    const anchors = [
        {href: 'https://v.gltu.edu.cn/kbcx/currentStudentSchedule.html?gnmkdm=N253508&ticket=private', innerText: '个人课表查询'}
    ];
    const document = {
        location,
        querySelectorAll: selector => selector === 'a[href]' ? anchors : [],
        querySelector: () => null,
        body: {innerText: '个人课表查询', cloneNode: () => ({innerHTML: '', querySelectorAll: () => []})}
    };
    const read = vm.runInNewContext(script, {document, window: {}, URL, URLSearchParams});
    const page = read('LOGIN', false);
    assert.equal(page.links.UPDATE, 'https://v.gltu.edu.cn/kbcx/currentStudentSchedule.html?gnmkdm=N253508');
    assert.equal(page.linkDiagnostics.labelMatches.UPDATE, 1);
});

test('timetable page title identifies an HTML-only route without calling an unknown endpoint', () => {
    const location = new URL('https://v.gltu.edu.cn/kbcx/currentStudentSchedule.html?gnmkdm=N253508');
    const document = {
        location,
        title: '个人课表查询',
        querySelectorAll: () => [],
        querySelector: () => null,
        body: {innerText: '课表', cloneNode: () => ({innerHTML: '<table>课表</table>', querySelectorAll: () => []})}
    };
    const window = {};
    const fetch = async () => { throw new Error('unknown endpoint must not be called'); };
    const read = vm.runInNewContext(script, {document, window, URL, URLSearchParams, fetch, AbortController, setTimeout, clearTimeout});
    const page = read('UPDATE', false);
    assert.equal(page.routeMatched, false);
    assert.equal(page.recognizedByTitle, true);
    assert.equal(page.url, 'https://v.gltu.edu.cn/kbcx/currentStudentSchedule.html?gnmkdm=N253508');
    assert.equal(page.ticket, undefined);
});

test('grade query uses the current school origin and merges all pages', async () => {
    const { page, calls, window } = run('GRADES', false, index => ({totalResult:2,items:[{kcmc:'test'+index}]}));
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(calls.length,2);
    assert.equal(calls[1][1].body.get('queryModel.currentPage'),'2');
    assert.equal(calls[1][1].mode,'same-origin');
    assert.equal(JSON.parse(window[page.ticket].json).items.length,2);
});

test('a missing page cannot be reported as a full response', async () => {
    const {page, window} = run('GRADES',false,index => ({totalResult:2,items:index === 1 ? [{}] : []}));
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(window[page.ticket].json,undefined);
    assert.equal(window[page.ticket].incomplete,true);
});

test('timetable reads only selected school term and returns schedule owner', async () => {
    const location = new URL('https://v.gltu.edu.cn/teaching/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N1');
    const window = {};
    const document = {
        location, querySelectorAll: () => [],
        querySelector: key => ({'#xnm':{value:'2026'}, '#xqm':{value:'12'}}[key]),
        body: {innerText:'', cloneNode: () => ({innerHTML:'',querySelectorAll:()=>[]})}
    };
    let sent;
    const fetch = async (url, options) => {
        sent = {url, options};
        return { ok:true, json:async () => ({kbList:[{kcmc:'示例课程'}],xsxx:{XH:'student01'}}) };
    };
    const run = vm.runInNewContext(script, {document,window,URL,URLSearchParams,fetch,AbortController,setTimeout,clearTimeout});
    const result = run('UPDATE',false);
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(result.term,'2026-2027 第2学期');
    assert.equal(sent.url.pathname,'/teaching/kbcx/xskbcx_cxXsgrkb.html');
    assert.equal(sent.options.body.get('xqm'),'12');
    assert.equal(window[result.ticket].student,'student01');
    assert.equal(JSON.parse(window[result.ticket].json).kbList.length,1);
});

test('WebVPN timetable route keeps its proxy path for the same-origin query', async () => {
    const location = new URL('https://v.gltu.edu.cn/https/77726476706e/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151');
    const window = {};
    const document = {
        location,
        querySelectorAll: () => [],
        querySelector: key => ({'#xnm': {value: '2026'}, '#xqm': {value: '12'}}[key]),
        body: {innerText: '', cloneNode: () => ({innerHTML: '<table>课表</table>', querySelectorAll: () => []})}
    };
    let requestedUrl;
    const fetch = async url => {
        requestedUrl = url;
        return {ok: true, json: async () => ({kbList: [{kcmc: '示例'}], totalResult: 1})};
    };
    const read = vm.runInNewContext(script, {document, window, URL, URLSearchParams, fetch, AbortController, setTimeout, clearTimeout});
    const page = read('UPDATE', false);
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(requestedUrl.origin, location.origin);
    assert.equal(requestedUrl.pathname, '/https/77726476706e/kbcx/xskbcx_cxXsgrkb.html');
    assert.equal(JSON.parse(window[page.ticket].json).kbList.length, 1);
});

test('a failed timetable endpoint is marked incomplete so the caller can use page HTML', async () => {
    const location = new URL('https://v.gltu.edu.cn/teaching/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N1');
    const window = {};
    const document = {
        location,
        querySelectorAll: () => [],
        querySelector: key => ({'#xnm': {value: '2026'}, '#xqm': {value: '12'}}[key]),
        body: {innerText: '', cloneNode: () => ({innerHTML: '<table>可解析的课表</table>', querySelectorAll: () => []})}
    };
    const read = vm.runInNewContext(script, {
        document, window, URL, URLSearchParams,
        fetch: async () => { throw new Error('network unavailable'); },
        AbortController, setTimeout, clearTimeout
    });
    const page = read('UPDATE', false);
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(window[page.ticket].incomplete, true);
    assert.match(page.html, /可解析的课表/);
});

test('timetable merges paged kbList responses before returning JSON', async () => {
    const first = Array.from({length: 100}, (_, index) => ({kcmc: 'course' + index}));
    const second = [{kcmc: 'course100'}];
    const calls = [];
    const window = {};
    const location = new URL('https://v.gltu.edu.cn/teaching/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N1');
    const document = {
        location,
        querySelectorAll: () => [],
        querySelector: key => ({'#xnm': {value: '2026'}, '#xqm': {value: '12'}}[key]),
        body: {innerText: '', cloneNode: () => ({innerHTML: '', querySelectorAll: () => []})}
    };
    const fetch = async (url, options) => {
        calls.push([url, options]);
        return {ok: true, json: async () => ({
            totalResult: 101,
            kbList: calls.length === 1 ? first : second,
            xsxx: {XH: 'student01'}
        })};
    };
    const read = vm.runInNewContext(script, {document, window, URL, URLSearchParams, fetch, AbortController, setTimeout, clearTimeout});
    const page = read('UPDATE', false);
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(calls.length, 2);
    assert.equal(JSON.parse(window[page.ticket].json).kbList.length, 101);
});
