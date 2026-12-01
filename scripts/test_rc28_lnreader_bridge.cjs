// Synthetic trusted plugin only; no network, no downloaded scripts.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const pending = new Map();
const sandbox = vm.createContext({ Native: {
  resolve(id, payload) { pending.get(id)?.(JSON.parse(payload)); },
  httpRequest() { throw new Error('Network forbidden in fixture'); },
}});
vm.runInContext(fs.readFileSync(path.join(__dirname, '../app/src/main/assets/lnreader-host.js'), 'utf8'), sandbox);
const host = sandbox.__host;
let seq = 0;
function call(fn, args) {
  const id = String(++seq);
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => { pending.delete(id); reject(new Error('Missing fixture reply')); }, 1000);
    pending.set(id, reply => { clearTimeout(timer); pending.delete(id); resolve(reply); });
    host.call(id, 'fixture', fn, JSON.stringify(args));
  });
}
async function main() {
  const raw = `exports.default = {
    id: 'fixture', name: 'Fixture', site: 'https://example.com',
    searchNovels: async (q, p) => [{name: q, path: '/novel/' + p}],
    parseNovel: async p => ({path:p, chapters:[{path:'/chapter/1'}]}),
    parsePage: async (p,n) => ({chapters:[{path:'/chapter/'+n}]}),
    parseChapter: async p => '<p>Fixture</p>',
    broken: async () => { let a={}; a.self=a; return a; },
    fails: async () => { throw new Error('fixture failure'); },
  };`;
  assert.equal(JSON.parse(host.install('fixture', raw)).ok.id, 'fixture');
  assert.equal((await call('searchNovels', ['query', 2])).ok[0].path, '/novel/2');
  assert.equal((await call('parseNovel', ['/novel/2'])).ok.chapters.length, 1);
  assert.equal((await call('parsePage', ['/novel/2','2'])).ok.chapters[0].path, '/chapter/2');
  assert.equal((await call('parseChapter', ['/chapter/1'])).ok, '<p>Fixture</p>');
  assert.match((await call('broken', [])).err, /non-serializable/);
  assert.match((await call('fails', [])).err, /fixture failure/);
  assert.match((await call('missing', [])).err, /has no/);
  assert.ok(JSON.parse(host.install('fixture', 'let a={};a.self=a;exports.default={id:"fixture",filters:a}')).err);
  assert.equal((await call('parseChapter', ['/chapter/1'])).ok, '<p>Fixture</p>');
  host.uninstall('fixture');
  assert.equal(host.isInstalled('fixture'), false);
  console.log('LNReader bridge fixture PASS');
}
main().catch(e => { console.error(e); process.exitCode = 1; });
