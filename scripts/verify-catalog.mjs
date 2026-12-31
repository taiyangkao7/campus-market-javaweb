import assert from 'node:assert/strict';
const base = process.argv[2] || 'http://127.0.0.1:18081';
const mode = process.argv[3] || 'full';
const checks = [];
async function request(path) {
  const response = await fetch(base + path, { signal: AbortSignal.timeout(10000) });
  const text = await response.text();
  return { status: response.status, text, json: () => JSON.parse(text) };
}
function check(name, condition) { assert.ok(condition, name); checks.push(name); }
if (mode === 'empty') {
  for (const route of ['/api/public/products', '/api/public/announcements']) {
    const r = await request(route);
    check('empty MySQL database: ' + route, r.status === 200 && r.json().data.total === 0);
  }
} else if (mode === 'revoked') {
  for (const route of ['/product/detail/1', '/api/public/products/1', '/announcement/detail/1', '/api/public/announcements/1']) {
    check('visibility rechecked: ' + route, (await request(route)).status === 404);
  }
  const r = await request('/api/public/products?sort=popular');
  check('revoked product removed from popularity', r.json().data.total === 14 && r.json().data.items[0].id === 2);
} else {
  let r = await request('/api/public/products');
  check('12 items, total 15, stable ID tie-break', r.status === 200 && r.json().data.total === 15 && r.json().data.items.length === 12 && r.json().data.items[0].id === 15);
  check('public JSON excludes contact and credentials', !r.text.includes('never-public-contact') && !r.text.includes('password') && !r.text.includes('catalog_fixture_seller'));
  r = await request('/api/public/products?page=2');
  check('second page has remaining records', r.json().data.items.map(p => p.id).join(',') === '3,2,1' && !r.json().data.hasNext);
  r = await request('/api/public/products?' + new URLSearchParams({keyword:'高数',categoryId:'1',areaId:'1',minPrice:'18',maxPrice:'18',courseName:'数学',major:'计算机',edition:'八版',page:'2'}));
  check('all filters and inclusive prices combine', r.status === 200 && r.json().data.total === 13 && r.json().data.items[0].id === 1);
  r = await request('/api/public/products?sort=popular');
  check('distinct favorites and deterministic popularity ties', r.json().data.items[0].id === 2 && r.json().data.items[1].id === 1 && r.json().data.items[0].favoriteCount === 2);
  r = await request('/api/public/products?' + new URLSearchParams({keyword:'%_!'}));
  check('LIKE wildcards escaped on MySQL', r.json().data.total === 1 && r.json().data.items[0].id === 15);
  r = await request('/api/public/products?' + new URLSearchParams({keyword:"' OR 1=1 --"}));
  check('injection remains literal input', r.status === 200 && r.json().data.total === 0);
  for (const id of [20,21,22,23,24,25]) {
    check('nonpublic detail denied: ' + id, (await request('/product/detail/' + id)).status === 404 && (await request('/api/public/products/' + id)).status === 404);
  }
  for (const query of ['page=0','page=2147483648','categoryId=-1','areaId=x','minPrice=-1','maxPrice=1.234','sort=unsupported','minPrice=30&maxPrice=10']) {
    r = await request('/api/public/products?' + query);
    check('invalid query rejected: ' + query, r.status === 400 && r.json().code === 40000);
  }
  r = await request('/product/list?' + new URLSearchParams({keyword:'高数',sort:'popular',categoryId:'1',areaId:'1'}));
  check('HTML preserves filters in next page', r.status === 200 && r.text.includes('page=2') && r.text.includes('sort=popular') && r.text.includes('keyword=%E9%AB%98%E6%95%B0'));
  r = await request('/product/list?keyword=does-not-exist');
  check('empty result and clear filter link', r.status === 200 && r.text.includes('暂无符合条件的商品') && r.text.includes('清除筛选'));
  r = await request('/api/public/products/1');
  check('missing image gets placeholder', r.json().data.imageUrl === '/images/product-placeholder.svg');
  for (const route of ['/', '/product/detail/1', '/announcement/list', '/announcement/detail/1']) check('page renders: ' + route, (await request(route)).status === 200);
  r = await request('/api/public/announcements');
  check('only published announcement returned', r.json().data.total === 1 && r.json().data.items[0].id === 1);
  for (const id of [2,3,99]) check('draft/future/missing announcement denied: ' + id, (await request('/announcement/detail/'+id)).status === 404);
}
console.log(JSON.stringify({mode, passed:checks.length, checks, result:'PASS'}));
