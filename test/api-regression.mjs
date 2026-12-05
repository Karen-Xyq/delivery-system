import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {once} from 'node:events';
import {mkdtemp, rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';

const temp = await mkdtemp(join(tmpdir(), 'campus-delivery-test-'));
let server;
let base;
let database = join(temp, 'test.db');
let scenarios = 0;

async function start() {
  server = spawn('java', ['-jar', 'out/campus-delivery.jar', '0', database],
    {windowsHide: true, stdio: ['ignore', 'pipe', 'inherit']});
  await new Promise((resolve, reject) => {
    let stdout = '';
    const timer = setTimeout(() => reject(Error('Server startup timed out')), 10000);
    server.once('error', error => { clearTimeout(timer); reject(error); });
    server.once('exit', code => { clearTimeout(timer); reject(Error('Backend exited: ' + code)); });
    server.stdout.on('data', chunk => {
      stdout += chunk.toString();
      const match = stdout.match(/http:\/\/127\.0\.0\.1:\d+/);
      if (match) {
        clearTimeout(timer);
        base = match[0];
        resolve();
      }
    });
  });
}

async function stop() {
  if (server && server.exitCode === null && server.signalCode === null) {
    const exited = once(server, 'exit');
    server.kill();
    await exited;
  }
}

async function ask(path, token, payload, accepted = 200) {
  const options = {headers: {}};
  if (token) options.headers.Authorization = 'Bearer ' + token;
  if (payload !== undefined) {
    options.method = 'POST';
    options.headers['Content-Type'] = 'application/json';
    options.body = JSON.stringify(payload);
  }
  const response = await fetch(base + '/api/' + path, options);
  const result = await response.json();
  assert.equal(response.status, accepted, path + ' ' + JSON.stringify(result));
  return result;
}

const auth = async actor => (await ask('session', null, {actor})).token;
const state = token => ask('state', token);
const send = (token, action, data = {}, status) => ask('action', token, {action, data}, status);
const order = (data, id) => data.orders.find(entry => entry.id === id);
const shop = (body, id) => body.subs.find(entry => entry.shop === id);
const actionData = (parent, item) => ({id: parent, sub: item.id});
const product = (data, id) => data.products.find(entry => entry.id === id);
function passed(name) {
  scenarios++;
  console.log('PASS ' + name);
}

try {
  await start();
  assert.equal((await ask('health')).status, 'ok');
  await ask('state', null, undefined, 401);
  const badOrigin = await fetch(base + '/api/actors', {headers: {Origin: 'https://example.invalid'}});
  assert.equal(badOrigin.status, 403);
  const customer = await auth('C0001'), second = await auth('C0002');
  const merchantA = await auth('M0001'), merchantB = await auth('M0004');
  const rider = await auth('R0001'), rider2 = await auth('R0002'), admin = await auth('A0001');
  const address = {name:'Test Customer',phone:'13800005562',detail:'Dormitory A',note:'door'};
  const open = await send(customer, 'address', address);
  const addressId = open.result;
  await send(second, 'address', {...address,id:addressId}, 404);
  await send(second, 'deleteAddress', {id:addressId}, 404);
  await send(customer, 'cart', {id:'p1',qty:2});
  await send(customer, 'cart', {id:'p11',qty:1});
  const input = {request:'cross-store',mode:'delivery',address:addressId};
  const main = (await send(customer,'create',input)).result;
  assert.equal((await send(customer,'create',input)).result, main);
  assert.equal((await state(second)).orders.length, 0);
  assert.equal((await state(merchantA)).orders.length, 0);
  const original = order(await state(customer), main);
  assert.equal(original.subs.length, 2);
  assert.equal(original.address.detail, address.detail);
  await send(customer,'address',{...address,id:addressId,detail:'Dormitory B'});
  await send(customer,'deleteAddress',{id:addressId});
  assert.equal(order(await state(customer),main).address.detail,'Dormitory A');
  const selection = await ask('order-search',customer,
    {min:original.total,max:original.total,keyword:'红烧肉',status:'待支付'});
  assert.deepEqual(selection.map(entry => entry.id),[main]);
  assert.deepEqual(await ask('order-search',second,{keyword:main}),[]);
  passed('two shops, idempotent creation, private address-book and frozen snapshot, combined filters');

  const previousStock = product(await state(customer),'p1').stock;
  assert.equal(order((await send(customer,'pay',{id:main,failure:true})).state,main).status,'待支付');
  assert.equal(product(await state(customer),'p1').stock,previousStock);
  const payments = await Promise.all([send(customer,'pay',{id:main}),send(customer,'pay',{id:main})]);
  assert.equal(order(payments[0].state,main).payment.id,order(payments[1].state,main).payment.id);
  assert.equal(product(await state(customer),'p1').stock,previousStock-2);
  assert.equal(order(await state(merchantA),main).subs.length,1);
  assert.equal(order(await state(merchantA),main).address,null);
  const pA=actionData(main,shop(original,'s1')), pB=actionData(main,shop(original,'s4'));
  await send(merchantA,'accept',pB,403);
  await send(customer,'accept',pA,403);
  await send(merchantA,'reject',{...pA,reason:'Out of ingredients'});
  assert.equal(product(await state(customer),'p1').stock,previousStock);
  assert.equal(shop(order(await state(merchantB),main),'s4').status,'待接单');
  await send(merchantB,'accept',pB);
  await send(merchantB,'ready',pB);
  const task = (await state(rider)).tasks.find(t => t.sub === pB.sub);
  assert.ok(task);
  await send(rider,'deliver',{task:task.id},409);
  await send(rider2,'take',{task:task.id},404);
  const moved = await send(admin,'reassign',{...pB,rider:'R0002',reason:'Shift change'});
  await send(rider,'take',{task:task.id},404);
  const limited = order(await state(rider2),main);
  assert.equal(limited.address.phone,'5562');
  assert.equal(limited.subs.length,1);
  await send(rider2,'take',{task:moved.result});
  await send(rider2,'deliver',{task:moved.result});
  const refund = (await state(admin)).refunds.find(entry => entry.sub === pA.sub);
  assert.equal(refund.amount,shop(original,'s1').total);
  await send(admin,'refund',{refund:refund.id,reason:'First attempt',failure:true});
  const actual = await send(admin,'refund',{refund:refund.id,reason:'Retry success'});
  await send(admin,'refund',{refund:refund.id,reason:'Duplicate success'});
  assert.equal(actual.state.refunds.find(entry => entry.id === refund.id).status,'已退款');
  assert.equal(order(await state(customer),main).status,'部分终止');
  assert.equal((await state(admin)).statistics['今日'].completed,1);
  passed('payment retry/concurrency, role boundaries, partial refund, rider reassignment and statistics');

  await send(customer,'cart',{id:'p1',qty:1});
  const old = product(await state(merchantA),'p1');
  await send(merchantA,'product',{...old,price:2000,expectedStock:old.stock});
  await send(customer,'create',{request:'priced',mode:'pickup'},409);
  await send(customer,'confirmPrices',{prices:{p1:1900}},409);
  await send(customer,'confirmPrices',{prices:{p1:2000}});
  const pickup = (await send(customer,'create',{request:'priced',mode:'pickup'})).result;
  const sub = order(await state(customer),pickup).subs[0];
  assert.equal(sub.items[0].price,2000);
  await send(customer,'pay',{id:pickup});
  const pick = actionData(pickup,sub);
  await send(merchantA,'accept',pick);
  await send(merchantA,'ready',pick);
  await send(merchantA,'pickupConfirm',pick);
  await send(customer,'dispute',pick);
  await send(admin,'advance',{minutes:30});
  assert.equal(order(await state(customer),pickup).status,'已取餐');
  await send(admin,'resolve',{...pick,next:'待取餐',reason:'Customer will collect'});
  await send(merchantA,'pickupConfirm',pick);
  await send(admin,'advance',{minutes:30});
  assert.equal(order(await state(customer),pickup).status,'已完成');
  passed('changed price confirmation, pickup dispute and 30-minute completion');

  await send(customer,'cart',{id:'p1',qty:1});
  const expiring = (await send(customer,'create',{request:'expiring',mode:'pickup'})).result;
  await send(admin,'advance',{minutes:15});
  await send(customer,'pay',{id:expiring},409);
  assert.equal(order(await state(customer),expiring).status,'已取消');
  passed('15-minute cancellation cannot be paid');

  const mutable=product(await state(merchantA),'p1');
  await send(merchantA,'product',{...mutable,stock:1,expectedStock:mutable.stock});
  await send(customer,'cart',{id:'p1',qty:1});
  await send(second,'cart',{id:'p1',qty:1});
  const firstId=(await send(customer,'create',{request:'last-item',mode:'pickup'})).result;
  const secondId=(await send(second,'create',{request:'last-item',mode:'pickup'})).result;
  const competing = await Promise.all([fetch(base+'/api/action',{
    method:'POST',headers:{Authorization:'Bearer '+customer,'Content-Type':'application/json'},
    body:JSON.stringify({action:'pay',data:{id:firstId}})}),
    fetch(base+'/api/action',{
      method:'POST',headers:{Authorization:'Bearer '+second,'Content-Type':'application/json'},
      body:JSON.stringify({action:'pay',data:{id:secondId}})})]);
  assert.deepEqual(competing.map(response=>response.status).sort(),[200,409]);
  assert.equal(product(await state(customer),'p1').stock,0);
  passed('two customers race for last stock; exactly one payment wins');

  await stop();
  await start();
  const reopened = await auth('C0001');
  assert.equal(order(await state(reopened),main).address.detail,'Dormitory A');
  assert.equal(order(await state(reopened),pickup).status,'已完成');
  passed('SQLite persists after backend restart');
  console.log(scenarios + ' scenario groups passed');
} finally {
  await stop();
  await rm(temp,{recursive:true,force:true,maxRetries:3,retryDelay:100});
}
