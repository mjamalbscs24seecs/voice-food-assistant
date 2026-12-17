const test = require('node:test');
const assert = require('node:assert');
process.env.LLM_PROVIDER = 'rules';
const { createMemoryStore } = require('../src/store/memoryStore');
const { createApp } = require('../src/app');

test('API flow: interpret, clarify, confirm order', async (t) => {
  const app = createApp(createMemoryStore());
  const server = app.listen(0);
  t.after(() => server.close());
  const base = `http://127.0.0.1:${server.address().port}/api`;
  const post = async (path, body) => {
    const res = await fetch(base + path, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) });
    return { status: res.status, body: await res.json() };
  };

  const list = await (await fetch(`${base}/restaurants`)).json();
  assert.strictEqual(list.length, 6);
  assert.ok(list[0].distanceKm <= list[1].distanceKm, 'sorted by distance');

  let r = await post('/voice/interpret', { restaurantId: 'burger-point', transcript: 'do burger add kar do', cart: [] });
  assert.ok(r.body.clarification);

  r = await post('/voice/interpret', { restaurantId: 'burger-point', transcript: 'zinger wala', cart: r.body.cart, pending: r.body.clarification });
  assert.strictEqual(r.body.source, 'clarification');
  assert.strictEqual(r.body.cart[0].itemId, 'bp-zinger');
  assert.strictEqual(r.body.cart[0].quantity, 2);
  const cart = r.body.cart.map((l) => ({ itemId: l.itemId, quantity: l.quantity }));

  r = await post('/voice/interpret', { restaurantId: 'burger-point', transcript: 'second one', cart, pending: { action: { type: 'add', quantity: 1 }, candidates: [{ itemId: 'bp-zinger' }, { itemId: 'bp-beef' }] } });
  assert.strictEqual(r.body.cart.find((l) => l.itemId === 'bp-beef').quantity, 1);

  r = await post('/orders', { restaurantId: 'burger-point', cart, deviceId: 'dev1' });
  assert.strictEqual(r.status, 400, 'unconfirmed order rejected');

  r = await post('/orders', { restaurantId: 'burger-point', cart: [{ itemId: 'bp-zinger', quantity: 2, unitPrice: 1 }], confirmed: true, deviceId: 'dev1' });
  assert.strictEqual(r.status, 201);
  assert.strictEqual(r.body.total, 1100 - 220 + 99, 'price and discount from menu, not client');

  const del = await (await fetch(`${base}/orders?deviceId=dev1`, { method: 'DELETE' })).json();
  assert.strictEqual(del.deleted, 1);

  r = await post('/study/events', { participantId: 'P01', condition: 'voice', taskId: 'T1', type: 'task_end', data: { seconds: 31, taps: 2 } });
  assert.strictEqual(r.status, 201);
  const csv = await (await fetch(`${base}/study/export.csv`)).text();
  assert.match(csv, /P01/);
});

test('spoken discovery flow from search to order', async (t) => {
  const app = createApp(createMemoryStore());
  const server = app.listen(0);
  t.after(() => server.close());
  const base = `http://127.0.0.1:${server.address().port}/api`;
  const home = { lat: 33.6425, lng: 72.993 };
  const say = async (transcript, state = {}) => {
    const res = await fetch(base + '/voice/interpret', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ transcript, location: home, ...state })
    });
    return res.json();
  };

  let r = await say('tell me the good burgers in my area');
  assert.strictEqual(r.intent, 'search');
  assert.ok(r.searchResults.length >= 4);
  assert.ok(r.searchResults.every((o) => o.rating >= 4), 'good = rated 4+');
  const results = r.searchResults.map((o) => ({ restaurantId: o.restaurantId, itemId: o.itemId }));

  r = await say('select the cheap one with large size and fast delivery', { results });
  assert.strictEqual(r.intent, 'select');
  assert.strictEqual(r.selected.size, 'large');
  const selected = { restaurantId: r.selected.restaurantId, itemId: r.selected.itemId };
  const restaurantId = r.restaurantId;
  const lastItemId = r.lastItemId;

  r = await say('what is the name of vendor what is the rating', { results, selected, restaurantId, lastItemId });
  assert.strictEqual(r.intent, 'ask_info');
  assert.match(r.reply, /The vendor is .+ rated/);

  r = await say('is there any discount', { results, selected, restaurantId, lastItemId });
  assert.strictEqual(r.intent, 'ask_info');
  assert.match(r.reply, /discount|off/i);

  r = await say('add to cart and tell me the full money of the order', { results, selected, restaurantId, lastItemId, cart: [] });
  assert.strictEqual(r.intent, 'modify_cart');
  assert.strictEqual(r.cart[0].itemId, selected.itemId);
  assert.match(r.reply, /full total is \d+ rupees/);
  const cart = r.cart.map((l) => ({ itemId: l.itemId, quantity: l.quantity }));

  r = await say('take my home location and place it', { results, selected, restaurantId, lastItemId, cart });
  assert.strictEqual(r.intent, 'confirm_order');

  const res = await fetch(base + '/orders', {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ restaurantId, cart, confirmed: true, deviceId: 'd2', inputMode: 'voice', deliveryAddress: { label: 'Home', text: 'House 1, H-12', ...home } })
  });
  const order = await res.json();
  assert.strictEqual(res.status, 201);
  assert.strictEqual(order.deliveryAddress.label, 'Home');
  assert.ok(order.etaMinutes > 0);
});

test('everything you can tap can also be said', async (t) => {
  const app = createApp(createMemoryStore());
  const server = app.listen(0);
  t.after(() => server.close());
  const say = async (transcript, state = {}) => (await fetch(`http://127.0.0.1:${server.address().port}/api/voice/interpret`, {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ transcript, ...state })
  })).json();

  let r = await say('open Desi Dhaba');
  assert.strictEqual(r.command.type, 'open_restaurant');
  assert.strictEqual(r.command.restaurantId, 'desi-dhaba');

  r = await say('what drinks do they have', { restaurantId: 'desi-dhaba' });
  assert.strictEqual(r.intent, 'read_menu');
  assert.match(r.reply, /Sweet Lassi/);
  assert.doesNotMatch(r.reply, /Biryani/);

  assert.deepStrictEqual((await say('go back')).command, { type: 'navigate', target: 'back' });
  assert.deepStrictEqual((await say('cart dikhao')).command, { type: 'navigate', target: 'cart' });
  assert.deepStrictEqual((await say('purane orders dikhao')).command, { type: 'navigate', target: 'orders' });
  assert.deepStrictEqual((await say('speak slower')).command, { type: 'set_setting', name: 'speech_rate', value: 'slower' });
  assert.strictEqual((await say('save this location as my home')).command.type, 'set_home');
  assert.strictEqual((await say('say that again')).command.type, 'repeat');

  r = await say('burgers under 500');
  assert.strictEqual(r.intent, 'search');
  assert.ok(r.searchResults.length > 0 && r.searchResults.every((o) => o.price <= 500));

  r = await say('call the rider for me');
  assert.strictEqual(r.intent, 'unknown');
  assert.match(r.reply, /can't do that/);
});
