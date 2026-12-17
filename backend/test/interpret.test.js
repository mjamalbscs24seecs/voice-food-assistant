const test = require('node:test');
const assert = require('node:assert');
const menu = require('../src/data/menu');
const { interpretWithRules } = require('../src/llm/rules');
const { handleInterpretation, applyActions } = require('../src/services/cartEngine');
const { parseModelJson } = require('../src/llm/prompt');

const bp = menu.find((r) => r._id === 'burger-point');

function run(text, cart = [], lastItemId = null) {
  const i = interpretWithRules(text, { lastItemId, restaurant: bp });
  return { i, r: handleInterpretation(bp, cart, i, lastItemId) };
}
const qty = (r, id) => (r.cart.find((l) => l.itemId === id) || { quantity: 0 }).quantity;

test('code-switched example from the proposal', () => {
  const { i, r } = run('Do zinger burgers add kar do, aur fries hata do', [{ itemId: 'bp-fries', quantity: 1 }]);
  assert.strictEqual(i.language, 'mixed');
  assert.strictEqual(qty(r, 'bp-zinger'), 2);
  assert.strictEqual(qty(r, 'bp-fries'), 0);
  assert.match(r.reply, /2 Zinger Burgers added and Fries removed/);
});

test('english add with number word', () => {
  const { r } = run('add three beef burgers and a cola');
  assert.strictEqual(qty(r, 'bp-beef'), 3);
  assert.strictEqual(qty(r, 'bp-cola'), 1);
  assert.strictEqual(r.totals.subtotal, 2100);
  // Burger Point: 20% off above 1000, capped at 300 off, plus 99 delivery
  assert.strictEqual(r.totals.discount, 300);
  assert.strictEqual(r.totals.total, 2100 - 300 + 99);
});

test('ambiguous "burger" asks a question and leaves cart unchanged', () => {
  const { r } = run('ek burger chahiye');
  assert.strictEqual(r.cart.length, 0);
  assert.ok(r.clarification);
  assert.deepStrictEqual(r.clarification.candidates.map((c) => c.itemId).sort(), ['bp-beef', 'bp-chicken', 'bp-zinger']);
  assert.strictEqual(r.clarification.action.quantity, 1);
});

test('"chicken" alone is ambiguous between chicken burger and nuggets', () => {
  const { r } = run('add chicken');
  assert.ok(r.clarification);
});

test('"make it two" uses the last changed item', () => {
  const { r } = run('make it two', [{ itemId: 'bp-zinger', quantity: 1 }], 'bp-zinger');
  assert.strictEqual(qty(r, 'bp-zinger'), 2);
});

test('change fries to one', () => {
  const { r } = run('change fries to one', [{ itemId: 'bp-fries', quantity: 3 }]);
  assert.strictEqual(qty(r, 'bp-fries'), 1);
});

test('"fries ek kar do" sets quantity when already in cart', () => {
  const { r } = run('fries ek kar do', [{ itemId: 'bp-fries', quantity: 4 }]);
  assert.strictEqual(qty(r, 'bp-fries'), 1);
});

test('removing a burger prefers the burger already in cart', () => {
  const { r } = run('burger hata do', [{ itemId: 'bp-beef', quantity: 2 }, { itemId: 'bp-fries', quantity: 1 }]);
  assert.strictEqual(qty(r, 'bp-beef'), 0);
  assert.strictEqual(r.clarification, null);
});

test('unavailable and unknown items are reported, not added', () => {
  const { r } = run('add hot wings and pizza');
  assert.strictEqual(r.cart.length, 0);
  assert.match(r.reply, /Hot Wings is not available/);
  assert.match(r.reply, /couldn't find pizza/);
});

test('speech typo "zingar" still matches', () => {
  const { r } = run('add one zingar burger');
  assert.strictEqual(qty(r, 'bp-zinger'), 1);
});

test('aliases: coke and pani', () => {
  const { r } = run('do coke aur ek pani');
  assert.strictEqual(qty(r, 'bp-cola'), 2);
  assert.strictEqual(qty(r, 'bp-water'), 1);
});

test('intents', () => {
  assert.strictEqual(run('checkout').i.intent, 'checkout');
  assert.strictEqual(run('bas itna hi').i.intent, 'checkout');
  assert.strictEqual(run('order confirm kar do').i.intent, 'confirm_order');
  assert.strictEqual(run('undo').i.intent, 'undo');
  assert.strictEqual(run('whats in my cart').i.intent, 'read_cart');
  assert.strictEqual(run('sab hata do').i.intent, 'clear_cart');
  assert.strictEqual(run('the weather is nice').i.intent, 'unknown');
});

test('quantities are capped and prices come from the menu', () => {
  const r = applyActions(bp, [{ itemId: 'bp-fries', quantity: 1 }], [{ type: 'add', itemId: 'bp-fries', itemText: 'fries', quantity: 500 }]);
  assert.strictEqual(qty(r, 'bp-fries'), 20);
  assert.strictEqual(r.cart[0].unitPrice, 250);
});

test('model output with made-up item id falls back to text matching', () => {
  const parsed = parseModelJson('```json\n{"intent":"modify_cart","actions":[{"type":"add","itemId":"fake-123","itemText":"nuggets","quantity":2}]}\n```');
  const r = handleInterpretation(bp, [], parsed, null);
  assert.strictEqual(qty(r, 'bp-nuggets'), 2);
});

test('large variants only when a size is said', () => {
  assert.strictEqual(qty(run('add a zinger burger').r, 'bp-zinger'), 1);
  assert.strictEqual(qty(run('add a large zinger burger').r, 'bp-zinger-l'), 1);
  assert.strictEqual(qty(run('ek bara zinger burger').r, 'bp-zinger-l'), 1);
  const amb = run('ek burger chahiye').r;
  assert.ok(amb.clarification.candidates.every((c) => !c.itemId.endsWith('-l')));
});

test('add to cart and tell me the total in one sentence', () => {
  const { i, r } = run('add to cart and tell me the full money of the order', [], 'bp-zinger-l');
  assert.strictEqual(i.intent, 'modify_cart');
  assert.strictEqual(i.actions.length, 1);
  assert.strictEqual(qty(r, 'bp-zinger-l'), 1);
  assert.match(r.reply, /full total is 819 rupees/); // 720 + 99, below the 1000 discount threshold
});
