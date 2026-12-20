// Express app (separate from server.js so tests can create it without listening).
const express = require('express');
const cors = require('cors');
const { interpret } = require('./llm');
const { handleInterpretation, priceCart, applyActions } = require('./services/cartEngine');
const { pickCandidate } = require('./services/matcher');
const discovery = require('./services/discovery');
const { planStep } = require('./agent/planner');
const { DEFAULT_LOCATION } = require('./data/menu');

const { tokens, closeTokens } = require('./services/text');

const HELP =
  'You can say things like: find good burgers near me, select the cheapest one, open Burger Point, read the menu, ' +
  'add two zinger burgers, remove the fries, what is the total, open my cart, go back, speak slower, or place the order.';

const priceCartEmpty = () => ({ subtotal: 0, discount: 0, discountText: null, deliveryFee: 0, total: 0, currency: 'PKR' });

const MAX_TRANSCRIPT = 500;

function createApp(store) {
  const app = express();
  app.use(cors());
  app.use(express.json({ limit: '400kb' }));

  const wrap = (fn) => (req, res, next) => Promise.resolve(fn(req, res, next)).catch(next);

  async function loadRestaurant(id, res) {
    const r = id && (await store.getRestaurant(String(id)));
    if (!r) res.status(404).json({ error: 'Restaurant not found' });
    return r;
  }

  app.get('/api/health', (req, res) => {
    res.json({ ok: true, store: store.kind, llm: process.env.LLM_PROVIDER || 'rules' });
  });

  /** Restaurants with rating, distance and delivery estimate. Optional ?lat=&lng= (defaults to NUST H-12). */
  app.get('/api/restaurants', wrap(async (req, res) => {
    const lat = parseFloat(req.query.lat);
    const lng = parseFloat(req.query.lng);
    const loc = Number.isFinite(lat) && Number.isFinite(lng) ? { lat, lng } : DEFAULT_LOCATION;
    const list = (await store.listAllRestaurants()).map(({ items, ...r }) => {
      const km = r.location ? discovery.distanceKm(loc, r.location) : 0;
      return { ...r, itemCount: items.length, distanceKm: Math.round(km * 10) / 10, etaMinutes: discovery.etaMinutes(r, km), discountText: (r.discounts || [])[0]?.text || null };
    });
    list.sort((a, b) => a.distanceKm - b.distanceKm);
    res.json(list);
  }));

  app.get('/api/restaurants/:id', wrap(async (req, res) => {
    const r = await loadRestaurant(req.params.id, res);
    if (r) res.json(r);
  }));

  /**
   * Voice command (also used for typed commands).
   * body: {
   *   transcript,
   *   restaurantId?,            current restaurant, if any
   *   cart: [{itemId, quantity}],
   *   lastItemId?,              last changed or selected item ("make it two", "add to cart")
   *   pending?,                 the "clarification" object from the previous response
   *   location?: {lat, lng},    the phone's location, for "near me"
   *   results?: [{restaurantId, itemId}],  the last search results shown
   *   selected?: {restaurantId, itemId}    the option the user selected
   * }
   */
  app.post('/api/voice/interpret', wrap(async (req, res) => {
    const { transcript, cart = [], lastItemId = null, pending = null, location = null, results = [], selected = null } = req.body || {};
    let { restaurantId = null } = req.body || {};
    const text = String(transcript || '').trim().slice(0, MAX_TRANSCRIPT);
    if (!text) return res.status(400).json({ error: 'transcript is required' });
    const started = Date.now();

    const all = await store.listAllRestaurants();
    if (!restaurantId && selected) restaurantId = selected.restaurantId;
    const restaurant = restaurantId ? all.find((r) => r._id === restaurantId) || null : null;
    const resultOptions = discovery.rebuildOptions(all, location, results);
    const selectedOption = selected ? discovery.rebuildOptions(all, location, [selected])[0] || null : null;

    // Answering a clarification question ("zinger wala", "the second one")?
    if (restaurant && pending && Array.isArray(pending.candidates) && pending.action) {
      const candidates = pending.candidates
        .map((c) => restaurant.items.find((i) => i._id === c.itemId))
        .filter(Boolean);
      const chosen = pickCandidate(text, candidates);
      if (chosen) {
        const result = applyActions(restaurant, cart, [{ ...pending.action, itemId: chosen._id, itemText: chosen.name }], lastItemId);
        return res.json({ ...result, restaurantId: restaurant._id, intent: 'modify_cart', transcript: text, source: 'clarification', language: null, latencyMs: Date.now() - started });
      }
    }

    const interpretation = await interpret({
      transcript: text, restaurant, cart, lastItemId, pending,
      results: resultOptions, selected: selectedOption, allRestaurants: all
    });
    const meta = {
      transcript: text,
      interpreted: { intent: interpretation.intent, actions: interpretation.actions, search: interpretation.search, select: interpretation.select, info: interpretation.info },
      source: interpretation.source,
      fallbackReason: interpretation.fallbackReason,
      language: interpretation.language
    };
    const priced = restaurant ? priceCart(restaurant, cart) : { lines: [], totals: priceCartEmpty() };
    const base = { cart: priced.lines, totals: priced.totals, changes: [], clarification: null, problems: [], lastItemId, restaurantId: restaurant ? restaurant._id : null };
    const done = (body) => {
      console.log(`[voice] "${text.slice(0, 120)}" -> ${body.intent} (${meta.source || base.source || '?'}${meta.fallbackReason ? ', fell back to rules' : ''})`);
      return res.json({ ...base, ...body, ...meta, latencyMs: Date.now() - started });
    };

    if (interpretation.intent === 'search') {
      const found = discovery.search(all, location, interpretation.search || {});
      return done({ intent: 'search', searchResults: found.options, reply: found.reply });
    }
    if (interpretation.intent === 'select') {
      const { option, reply } = discovery.select(resultOptions, interpretation.select || {});
      if (!option) return done({ intent: 'select', reply });
      const r = all.find((x) => x._id === option.restaurantId);
      const sameRestaurant = restaurant && restaurant._id === r._id;
      const newCart = sameRestaurant ? priced : priceCart(r, []);
      const note = !sameRestaurant && priced.lines.length ? ` I started a new cart for ${r.name}.` : '';
      return done({
        intent: 'select', selected: option, restaurantId: r._id, lastItemId: option.itemId,
        cart: newCart.lines, totals: newCart.totals, reply: reply + note
      });
    }
    if (interpretation.intent === 'ask_info') {
      const topics = (interpretation.info && interpretation.info.topics) || [];
      return done({ intent: 'ask_info', reply: discovery.answerInfo(topics, restaurant, selectedOption, priced.totals) });
    }
    // ---- App commands: the phone carries these out; the server only confirms and words the reply ----
    const it = interpretation.intent;
    if (it === 'navigate') {
      const n = interpretation.navigate;
      const target = (typeof n === 'string' ? n : n && n.target) || 'home';
      const words = { home: 'Going to the home screen.', back: 'Going back.', menu: 'Showing the menu.', cart: 'Opening your cart.', orders: 'Showing your past orders.', settings: 'Opening settings.' };
      return done({ intent: 'navigate', command: { type: 'navigate', target }, reply: words[target] || 'Okay.' });
    }
    if (it === 'open_restaurant') {
      const name = interpretation.restaurantName || '';
      const nameTokens = tokens(name);
      const r = all.find((x) => tokens(x.name).filter((w) => w.length > 3).every((w) => nameTokens.some((t) => closeTokens(t, w))))
        || all.find((x) => tokens(x.name).some((w) => w.length > 3 && nameTokens.some((t) => closeTokens(t, w))));
      if (!r) return done({ intent: 'unknown', reply: `I couldn't find a restaurant called ${name}. Say "go home" to hear the list.` });
      const offer = (r.discounts || [])[0];
      return done({
        intent: 'open_restaurant', command: { type: 'open_restaurant', restaurantId: r._id }, restaurantId: r._id,
        reply: `Opening ${r.name}, rated ${r.rating}. ${offer ? `Offer: ${offer.text}. ` : ''}Say read the menu, or tell me what to add.`
      });
    }
    if (it === 'read_menu') {
      if (!restaurant) return done({ intent: 'needs_restaurant', reply: 'Open a restaurant first, for example: open Burger Point.' });
      const cat = interpretation.menuCategory ? tokens(interpretation.menuCategory) : [];
      let items = restaurant.items.filter((i) => i.available !== false);
      if (cat.length) {
        const byCat = items.filter((i) => tokens(`${i.category} ${(i.tags || []).join(' ')}`).some((w) => cat.some((c) => closeTokens(c, w))));
        if (byCat.length) items = byCat;
      }
      const list = items.slice(0, 12).map((i) => `${i.name}, ${i.price}`).join('. ');
      return done({ intent: 'read_menu', reply: `${restaurant.name} has: ${list}. Prices are in rupees.` });
    }
    if (it === 'read_results') {
      if (!resultOptions.length) return done({ intent: 'read_results', reply: 'There are no search results yet. Say, for example: find good burgers near me.' });
      const spoken = resultOptions.slice(0, 5).map((o, i) => `${i + 1}. ${o.itemName} from ${o.restaurantName}, ${o.price} rupees, rated ${o.rating}, about ${o.etaMinutes} minutes.`);
      return done({ intent: 'read_results', reply: spoken.join(' ') });
    }
    if (it === 'set_setting' && interpretation.setting) {
      const { name, value } = interpretation.setting;
      const words = {
        speak_replies: value === 'off' ? 'Okay, I will stop speaking. Replies will still show on screen.' : 'Okay, I will speak my replies.',
        reduce_motion: value === 'off' ? 'Animations are on.' : 'Animations reduced.',
        large_text: value === 'off' ? 'Normal text size.' : 'Text is now larger.',
        speech_rate: value === 'slower' ? 'Okay, I will speak more slowly.' : value === 'faster' ? 'Okay, I will speak faster.' : 'Normal speaking speed.'
      };
      return done({ intent: 'set_setting', command: { type: 'set_setting', name, value }, reply: words[name] });
    }
    if (it === 'set_home') {
      return done({ intent: 'set_home', command: { type: 'set_home' }, reply: 'Saving your current location as home.' });
    }
    if (it === 'repeat') {
      return done({ intent: 'repeat', command: { type: 'repeat' }, reply: '' });
    }
    if (it === 'unknown' || (it === 'help' && !restaurant)) {
      return done({ intent: it, reply: it === 'help' ? HELP : `Sorry, I can't do that. ${HELP}` });
    }

    if (!restaurant) {
      const reply = interpretation.intent === 'help'
        ? 'Say, for example: tell me the good burgers in my area. Then: select the cheapest large one with fast delivery.'
        : 'First tell me what you would like, for example: find good burgers near me. Or pick a restaurant from the list.';
      return done({ intent: interpretation.intent === 'unknown' ? 'unknown' : 'needs_restaurant', reply });
    }
    const result = handleInterpretation(restaurant, cart, interpretation, lastItemId);
    done(result);
  }));

  /** Touch edits and clarification taps use the same validation path. body: { restaurantId, cart, actions } */
  /**
   * Screen agent: the phone sends the spoken goal, the steps so far and the
   * current screen's elements; the reply is ONE next action (see agent/planner.js).
   */
  app.post('/api/agent/step', wrap(async (req, res) => {
    const body = req.body || {};
    if (!String(body.goal || '').trim()) return res.status(400).json({ error: 'goal is required' });
    const started = Date.now();
    const result = await planStep(body);
    const screen = body.screen || {};
    if (result.step === 1) console.log(`[agent] goal: "${String(body.goal).slice(0, 200)}"`);
    console.log(`[agent] step ${result.step} in ${screen.package || '?'}: ${result.action}` +
      `${result.targetLabel ? ` "${result.targetLabel}"` : ''}${result.text ? ` text="${String(result.text).slice(0, 60)}"` : ''}` +
      ` (${result.source}, ${Date.now() - started} ms)${result.reason ? ` - ${String(result.reason).slice(0, 160)}` : ''}`);
    res.json(result);
  }));

  app.post('/api/cart/apply', wrap(async (req, res) => {
    const { restaurantId, cart = [], actions = [], lastItemId = null } = req.body || {};
    const restaurant = await loadRestaurant(restaurantId, res);
    if (!restaurant) return;
    if (!Array.isArray(actions)) return res.status(400).json({ error: 'actions must be an array' });
    res.json(applyActions(restaurant, cart, actions.slice(0, 20), lastItemId));
  }));

  /** Re-prices a cart from stored prices. body: { restaurantId, cart } */
  app.post('/api/cart/quote', wrap(async (req, res) => {
    const restaurant = await loadRestaurant(req.body?.restaurantId, res);
    if (!restaurant) return;
    const priced = priceCart(restaurant, req.body.cart);
    res.json({ cart: priced.lines, totals: priced.totals });
  }));

  /**
   * Places a simulated order. Requires confirmed: true, which the app sends only after
   * the user explicitly confirms on the review screen.
   * body: { restaurantId, cart, confirmed, deviceId, inputMode }
   */
  app.post('/api/orders', wrap(async (req, res) => {
    const { restaurantId, cart, confirmed, deviceId = null, inputMode = 'unknown', deliveryAddress = null } = req.body || {};
    if (confirmed !== true) return res.status(400).json({ error: 'Order must be explicitly confirmed by the user' });
    const restaurant = await loadRestaurant(restaurantId, res);
    if (!restaurant) return;
    const priced = priceCart(restaurant, cart);
    if (!priced.lines.length) return res.status(400).json({ error: 'Cart is empty' });
    const unavailable = priced.lines.filter((l) => restaurant.items.find((i) => i._id === l.itemId).available === false);
    if (unavailable.length) return res.status(409).json({ error: `Not available: ${unavailable.map((l) => l.name).join(', ')}` });
    const addr = deliveryAddress && Number.isFinite(deliveryAddress.lat) && Number.isFinite(deliveryAddress.lng)
      ? { label: String(deliveryAddress.label || 'Home').slice(0, 40), text: String(deliveryAddress.text || '').slice(0, 200), lat: deliveryAddress.lat, lng: deliveryAddress.lng }
      : null;
    const km = addr && restaurant.location ? discovery.distanceKm(addr, restaurant.location) : 0;
    const order = await store.createOrder({
      deviceId,
      deliveryAddress: addr,
      etaMinutes: discovery.etaMinutes(restaurant, km),
      restaurantId: restaurant._id,
      restaurantName: restaurant.name,
      lines: priced.lines,
      ...priced.totals,
      inputMode,
      status: 'placed (simulated)'
    });
    res.status(201).json(order);
  }));

  app.get('/api/orders', wrap(async (req, res) => {
    res.json(await store.listOrders(req.query.deviceId));
  }));

  /** Lets users delete their saved history (privacy requirement in the proposal). */
  app.delete('/api/orders', wrap(async (req, res) => {
    const deviceId = req.query.deviceId;
    if (!deviceId) return res.status(400).json({ error: 'deviceId is required' });
    res.json({ deleted: await store.deleteOrders(deviceId) });
  }));

  // ---- Usability study logging (anonymous participant ids only) ----
  app.post('/api/study/events', wrap(async (req, res) => {
    const { participantId, condition, taskId, type, data } = req.body || {};
    if (!participantId || !type) return res.status(400).json({ error: 'participantId and type are required' });
    res.status(201).json(await store.addStudyEvent({ participantId: String(participantId), condition, taskId, type, data }));
  }));

  app.get('/api/study/events', wrap(async (req, res) => {
    res.json(await store.listStudyEvents());
  }));

  app.get('/api/study/export.csv', wrap(async (req, res) => {
    const events = await store.listStudyEvents();
    const cols = ['createdAt', 'participantId', 'condition', 'taskId', 'type', 'data'];
    const esc = (v) => `"${String(v ?? '').replace(/"/g, '""')}"`;
    const rows = events.map((e) => cols.map((c) => esc(c === 'data' ? JSON.stringify(e.data ?? {}) : e[c])).join(','));
    res.type('text/csv').send([cols.join(','), ...rows].join('\n'));
  }));

  app.delete('/api/study/events', wrap(async (req, res) => {
    res.json({ deleted: await store.deleteStudyEvents() });
  }));

  app.use((req, res) => res.status(404).json({ error: 'Not found' }));
  // eslint-disable-next-line no-unused-vars
  app.use((err, req, res, next) => {
    console.error(err);
    res.status(500).json({ error: 'Server error', detail: err.message });
  });

  return app;
}

module.exports = { createApp };
