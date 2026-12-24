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
