// Validates interpreted actions against the restaurant's menu and applies them to the cart.
// Prices and totals always come from the stored menu, never from the language model.
const { matchItem } = require('./matcher');

const MAX_QTY_PER_ITEM = 20;
const DELIVERY_FEE = Number(process.env.DELIVERY_FEE || 99);
const COUNTABLE = new Set(['burger', 'pizza', 'pepsi', 'cola', 'lassi', 'naan', 'nugget', 'wing']);

function plural(name, q) {
  if (q === 1) return name;
  const last = name.split(' ').pop().toLowerCase();
  return COUNTABLE.has(last) ? `${name}s` : name;
}

function listWords(words, conj = 'or') {
  if (words.length <= 1) return words.join('');
  return `${words.slice(0, -1).join(', ')} ${conj} ${words[words.length - 1]}`;
}

/** Rebuilds cart lines from item ids + quantities using stored prices. Drops unknown items. */
function priceCart(restaurant, cart) {
  const lines = [];
  for (const l of cart || []) {
    const item = restaurant.items.find((i) => i._id === l.itemId);
    const quantity = Math.min(MAX_QTY_PER_ITEM, Math.max(0, parseInt(l.quantity, 10) || 0));
    if (!item || quantity === 0) continue;
    const existing = lines.find((x) => x.itemId === item._id);
    if (existing) {
      existing.quantity = Math.min(MAX_QTY_PER_ITEM, existing.quantity + quantity);
      existing.lineTotal = existing.quantity * existing.unitPrice;
    } else {
      lines.push({ itemId: item._id, name: item.name, unitPrice: item.price, quantity, lineTotal: item.price * quantity });
    }
  }
  return { lines, totals: computeTotals(restaurant, lines) };
}

/** Subtotal, best applicable discount, delivery fee and total, all from stored data. */
function computeTotals(restaurant, lines) {
  const subtotal = lines.reduce((s, l) => s + l.lineTotal, 0);
  let deliveryFee = lines.length ? (restaurant.deliveryFee ?? DELIVERY_FEE) : 0;
  let discount = 0;
  let discountText = null;
  if (lines.length) {
    for (const d of restaurant.discounts || []) {
      if (subtotal < (d.minOrder || 0)) continue;
      let off = 0;
      if (d.type === 'percent') off = Math.min(Math.round((subtotal * d.value) / 100), d.maxOff ?? Infinity);
      else if (d.type === 'flat') off = Math.min(d.value, subtotal);
      else if (d.type === 'free_delivery') off = deliveryFee;
      if (off > discount) {
        discount = off;
        discountText = d.text;
      }
    }
  }
  const total = subtotal - discount + deliveryFee;
  return { subtotal, discount, discountText, deliveryFee, total, currency: 'PKR' };
}

function summarize(priced) {
  if (!priced.lines.length) return 'Your cart is empty.';
  const parts = priced.lines.map((l) => `${l.quantity} ${plural(l.name, l.quantity)}`);
  const t = priced.totals;
  const money = t.discount
    ? `Subtotal ${t.subtotal} rupees, discount ${t.discount} rupees, delivery ${t.deliveryFee} rupees. Your full total is ${t.total} rupees.`
    : `Subtotal ${t.subtotal} rupees plus ${t.deliveryFee} rupees delivery. Your full total is ${t.total} rupees.`;
  return `You have ${listWords(parts, 'and')}. ${money}`;
}

/** Resolves one action's item. Returns { item } | { clarify } | { problem }. */
function resolveItem(action, restaurant, cartIds) {
  if (action.itemId) {
    const item = restaurant.items.find((i) => i._id === action.itemId);
    if (item) return { item };
  }
  if (!action.itemText) return { problem: 'Which item do you mean?' };
  const preferIds = action.type === 'add' ? [] : cartIds;
  // For remove/change, look in the cart first so "burger" means the burger you already have.
  if (action.type !== 'add' && cartIds.length) {
    const inCart = restaurant.items.filter((i) => cartIds.includes(i._id));
    const m = matchItem(action.itemText, inCart);
    if (m.status === 'match') return { item: m.item };
    if (m.status === 'ambiguous') return { clarify: m.candidates };
  }
  const m = matchItem(action.itemText, restaurant.items, preferIds);
  if (m.status === 'match') return { item: m.item };
  if (m.status === 'ambiguous') return { clarify: m.candidates };
  return { problem: `I couldn't find ${action.itemText} on the ${restaurant.name} menu.` };
}

/**
 * Applies validated actions.
 * Returns { cart, totals, changes, clarification, problems, reply, lastItemId }
 */
function applyActions(restaurant, cart, actions, lastItemId = null) {
  const qty = new Map();
  for (const l of priceCart(restaurant, cart).lines) qty.set(l.itemId, l.quantity);

  const changes = [];
  const problems = [];
  const said = [];
  let clarification = null;
  let last = lastItemId;

  for (const raw of actions) {
    const action = { ...raw };
    const r = resolveItem(action, restaurant, [...qty.keys()]);
    if (r.problem) {
      problems.push(r.problem);
      continue;
    }
    if (r.clarify) {
      if (!clarification) {
        const names = r.clarify.map((c) => c.name);
        clarification = {
          question: `Which one would you like: ${listWords(names)}?`,
          action: { type: action.type, quantity: action.quantity },
          candidates: r.clarify.map((c) => ({ itemId: c._id, name: c.name, price: c.price, available: c.available !== false }))
        };
      }
      continue;
    }

    const item = r.item;
    const current = qty.get(item._id) || 0;
    let type = action.type;
    if (type === 'set_quantity_or_add') type = current > 0 ? 'set_quantity' : 'add';

    if ((type === 'add' || type === 'set_quantity') && item.available === false) {
      problems.push(`Sorry, ${item.name} is not available right now.`);
      continue;
    }
    if (action.quantity !== null && action.quantity !== undefined && (action.quantity < 0 || !Number.isInteger(action.quantity))) {
      problems.push(`${action.quantity} is not a valid quantity.`);
      continue;
    }

    if (type === 'add') {
      const n = action.quantity || 1;
      const next = Math.min(MAX_QTY_PER_ITEM, current + n);
      if (next === current) {
        problems.push(`You can order at most ${MAX_QTY_PER_ITEM} ${plural(item.name, 2)}.`);
        continue;
      }
      qty.set(item._id, next);
      changes.push({ type: 'add', itemId: item._id, name: item.name, from: current, to: next });
      said.push(`${next - current} ${plural(item.name, next - current)} added`);
    } else if (type === 'remove') {
      if (current === 0) {
        problems.push(`${item.name} is not in your cart.`);
        continue;
      }
      const n = action.quantity ? Math.min(action.quantity, current) : current;
      const next = current - n;
      if (next === 0) qty.delete(item._id);
      else qty.set(item._id, next);
      changes.push({ type: 'remove', itemId: item._id, name: item.name, from: current, to: next });
      said.push(next === 0 ? `${item.name} removed` : `${item.name} reduced to ${next}`);
    } else if (type === 'set_quantity') {
      if (action.quantity === null || action.quantity === undefined) {
        problems.push(`How many ${plural(item.name, 2)} would you like?`);
        last = item._id;
        continue;
      }
      const next = Math.min(MAX_QTY_PER_ITEM, action.quantity);
      if (next === current) {
        said.push(`You already have ${current} ${plural(item.name, current)}`);
        last = item._id;
        continue;
      }
      if (next === 0) qty.delete(item._id);
      else qty.set(item._id, next);
      changes.push({ type: 'set_quantity', itemId: item._id, name: item.name, from: current, to: next });
      said.push(next === 0 ? `${item.name} removed` : `${item.name} changed to ${next}`);
    }
    last = item._id;
  }

  const priced = priceCart(restaurant, [...qty.entries()].map(([itemId, quantity]) => ({ itemId, quantity })));
  const sentences = [];
  if (said.length) sentences.push(`${listWords(said, 'and')}.`);
  sentences.push(...problems);
  if (clarification) sentences.push(clarification.question);
  const reply = sentences.join(' ').replace(/^./, (c) => c.toUpperCase());

  return { cart: priced.lines, totals: priced.totals, changes, clarification, problems, reply, lastItemId: last };
}

const HELP_TEXT =
  'You can say things like: add two zinger burgers, fries hata do, make it three, what is in my cart, or checkout. You can also use the buttons at any time.';

/** Turns an interpretation into the full response the app needs. */
function handleInterpretation(restaurant, cart, interpretation, lastItemId) {
  const priced = priceCart(restaurant, cart);
  const base = { intent: interpretation.intent, cart: priced.lines, totals: priced.totals, changes: [], clarification: null, problems: [], lastItemId };

  switch (interpretation.intent) {
    case 'modify_cart': {
      const r = applyActions(restaurant, cart, interpretation.actions, lastItemId);
      // "add to cart and tell me the full money": answer both parts.
      if (interpretation.readTotal && r.cart.length) r.reply = `${r.reply} ${summarize({ lines: r.cart, totals: r.totals })}`;
      return { ...base, ...r };
    }
    case 'read_cart':
      return { ...base, reply: summarize(priced) };
    case 'checkout':
      return {
        ...base,
        reply: priced.lines.length
          ? `${summarize(priced)} Say confirm to place the order, or tell me what to change.`
          : 'Your cart is empty. Add something first.'
      };
    case 'confirm_order':
      return { ...base, reply: priced.lines.length ? 'Okay, confirming your order.' : 'Your cart is empty, so there is nothing to confirm.' };
    case 'cancel_order':
      return { ...base, reply: 'Okay, the order is cancelled. Your cart is still here if you change your mind.' };
    case 'clear_cart': {
      const empty = priceCart(restaurant, []);
      return { ...base, cart: empty.lines, totals: empty.totals, reply: 'Your cart is now empty.', changes: priced.lines.map((l) => ({ type: 'remove', itemId: l.itemId, name: l.name, from: l.quantity, to: 0 })) };
    }
    case 'undo':
      return { ...base, reply: 'Undoing the last change.' };
    case 'help':
      return { ...base, reply: HELP_TEXT };
    default:
      return { ...base, intent: 'unknown', reply: "Sorry, I didn't understand that. You can say, for example, add two zinger burgers, or use the buttons." };
  }
}

module.exports = { computeTotals, priceCart, applyActions, handleInterpretation, summarize, MAX_QTY_PER_ITEM, DELIVERY_FEE };
