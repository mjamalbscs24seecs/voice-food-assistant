const test = require('node:test');
const assert = require('node:assert');
const { planStep, guardAction, parseGoal } = require('../src/agent/planner');

process.env.LLM_PROVIDER = 'rules';

const el = (i, text, extra = {}) => ({ i, text, ...extra });

test('goal parsing finds the app, the food and the preference', () => {
  assert.deepStrictEqual(parseGoal('Foodpanda se sasta zinger burger order karo'), { app: 'foodpanda', query: 'zinger burger', sort: 'price' });
  assert.strictEqual(parseGoal('find the best biryani near me').query, 'biryani');
  assert.strictEqual(parseGoal('fast pizza please').sort, 'time');
});

test('opens the app named in the goal first', async () => {
  const r = await planStep({ goal: 'order a zinger burger from foodpanda', screen: { package: 'com.google.android.apps.nexuslauncher', elements: [] }, history: [] });
  assert.strictEqual(r.action, 'open_app');
  assert.strictEqual(r.text, 'foodpanda');
});

test('types the search, then opens the cheapest result, then adds to cart, then stops', async () => {
  const goal = 'cheap zinger burger on foodpanda add to cart';
  const pkg = 'com.global.foodpanda.android';
  let history = [{ action: 'open_app', text: 'foodpanda', result: 'ok' }];

  let r = await planStep({ goal, history, screen: { package: pkg, elements: [el(0, '', { desc: 'Search for restaurants and dishes', edit: true, click: true }), el(1, 'Offers', { click: true })] } });
  assert.strictEqual(r.action, 'type');
  assert.strictEqual(r.text, 'zinger burger');
  history.push({ action: 'type', text: r.text, targetLabel: r.targetLabel, result: 'ok' });

  const results = [
    el(0, 'zinger burger', { edit: true }),
    el(1, '', { click: true }), el(2, 'Burger Lab', { parent: 1 }), el(3, 'Zinger Burger Rs. 690', { parent: 1 }), el(4, '4.6', { parent: 1 }),
    el(5, '', { click: true }), el(6, 'Zinger Shack', { parent: 5 }), el(7, 'Zinger Burger Rs. 520', { parent: 5 }), el(8, '4.1', { parent: 5 }),
    el(9, 'Filters', { click: true })
  ];
  r = await planStep({ goal, history, screen: { package: pkg, elements: results } });
  assert.strictEqual(r.action, 'tap');
  assert.strictEqual(r.target, 5, 'cheapest one (Rs 520) is chosen');
  history.push({ action: 'tap', target: 5, targetLabel: r.targetLabel, picked: r.picked, result: 'ok' });

  r = await planStep({ goal, history, screen: { package: pkg, elements: [el(0, 'Zinger Burger'), el(1, 'Add to cart', { click: true })] } });
  assert.strictEqual(r.action, 'tap');
  assert.strictEqual(r.target, 1);
  history.push({ action: 'tap', target: 1, targetLabel: 'Add to cart', added: r.added, result: 'ok' });

  r = await planStep({ goal, history, screen: { package: pkg, elements: [el(0, 'View cart Rs 520', { click: true })] } });
  assert.strictEqual(r.action, 'done');
});

test('never taps place order or pay, even if proposed', () => {
  const elements = [{ i: 3, text: 'Place order', click: true }, { i: 4, text: '', click: true }, { i: 5, text: 'Pay now Rs 1,200', parent: 4 }];
  assert.strictEqual(guardAction({ action: 'tap', target: 3, say: 'x' }, elements).action, 'done');
  const r = guardAction({ action: 'tap', target: 4, say: 'x' }, elements);
  assert.strictEqual(r.action, 'done');
  assert.ok(r.blocked);
});

test('never types into password fields or types codes', () => {
  const elements = [{ i: 1, text: '', desc: 'Password', edit: true }, { i: 2, text: 'Phone', edit: true }];
  assert.strictEqual(guardAction({ action: 'type', target: 1, text: 'abc', say: '' }, elements).action, 'ask_user');
  assert.strictEqual(guardAction({ action: 'type', target: 2, text: '0300 1234567', say: '' }, elements).action, 'ask_user');
});

test('rejects unknown actions and missing elements', () => {
  assert.strictEqual(guardAction({ action: 'tap_anywhere', say: '' }, []).action, 'ask_user');
  assert.strictEqual(guardAction({ action: 'tap', target: 99, say: '' }, []).action, 'scroll');
});

test('leaves the assistant app and opens Foodpanda when no app is named', async () => {
  const r = await planStep({ goal: 'cheap zinger burger add to cart', screen: { package: 'com.hci.voicefood', elements: [{ i: 0, text: 'Start voice order', click: true }] }, history: [] });
  assert.strictEqual(r.action, 'open_app');
  assert.strictEqual(r.text, 'foodpanda');
});
