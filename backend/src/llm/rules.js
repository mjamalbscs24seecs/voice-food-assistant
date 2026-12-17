// Keyword parser for English and Roman-Urdu food orders. Used when LLM_PROVIDER=rules
// or as a fallback when the language model cannot be reached. It is intentionally
// simple: the language model handles the many phrasings this cannot.
const { normalize, tokens } = require('../services/text');
const { matchItem, ORDINALS } = require('../services/matcher');
const { closeTokens } = require('../services/text');

const NUMBER_WORDS = {
  a: 1, an: 1, one: 1, ek: 1, aik: 1, single: 1,
  two: 2, do: 2, double: 2, couple: 2,
  three: 3, teen: 3, tin: 3,
  four: 4, char: 4, chaar: 4,
  five: 5, panch: 5, paanch: 5, panj: 5,
  six: 6, chay: 6, che: 6, chhe: 6,
  seven: 7, saat: 7, sat: 7,
  eight: 8, aath: 8, ath: 8,
  nine: 9, nau: 9,
  ten: 10, das: 10, dus: 10,
  zero: 0
};
// "do" means "two" unless it follows one of these (as in "add kar do", "hata do").
const DO_VERB_PREFIX = new Set(['kar', 'hata', 'daal', 'dal', 'de', 'nikal', 'laga', 'bana', 'badal', 'rakh', 'add', 'remove', 'kam', 'zyada', 'ziada', 'bata', 'suna', 'parh', 'dikha', 'confirm', 'cancel', 'place', 'khatam', 'clear', 'saaf']);

const REMOVE_WORDS = new Set(['remove', 'delete', 'hata', 'hatao', 'hatado', 'nikal', 'nikalo', 'nikaal', 'minus', 'drop', 'without', 'mat', 'nahi', 'nahin']);
const SET_WORDS = new Set(['change', 'make', 'set', 'update', 'badal', 'badlo', 'kam', 'zyada', 'ziada']);
const ADD_WORDS = new Set(['add', 'daal', 'dal', 'dalo', 'daalo', 'laga', 'lagao', 'want', 'chahiye', 'chahye', 'give', 'get', 'include', 'plus', 'order', 'mangwa', 'mangwao', 'bhej', 'need', 'like']);
const PRONOUNS = new Set(['it', 'that', 'this', 'isko', 'usko', 'ise', 'use', 'ye', 'yeh', 'wo', 'woh', 'them', 'inko', 'unko', 'same']);
const FILLER = new Set([
  'please', 'plz', 'kar', 'karo', 'kardo', 'karein', 'kardein', 'de', 'dein', 'den', 'dena', 'mujhe', 'muje', 'me', 'mein', 'main',
  'i', 'id', 'would', 'we', 'you', 'can', 'could', 'will', 'just', 'only', 'sirf', 'bas', 'the', 'of', 'to', 'ko', 'se', 'ka', 'ki', 'ke', 'hai',
  'hain', 'ho', 'ji', 'yaar', 'bhai', 'my', 'mera', 'meri', 'mere', 'from', 'in', 'into', 'cart', 'also', 'bhi', 'more', 'extra', 'aur',
  'and', 'then', 'phir', 'is', 'are', 'quantity', 'number', 'wala', 'wali', 'wale', 'some', 'with', 'for', 'us', 'hum', 'hamein', 'out', 'take', 'put',
  'item', 'items', 'piece', 'pieces', 'pcs', 'plate', 'plates', 'glass', 'glasses', 'bottle', 'bottles', 'ok', 'okay', 'acha', 'theek'
]);

function hasPhrase(text, phrases) {
  return phrases.some((p) => new RegExp(`(^| )${p}( |$)`).test(text));
}

function detectIntent(text) {
  if (hasPhrase(text, ['undo', 'wapis kar do', 'wapas kar do', 'undo kar do', 'pichla wapis', 'undo that'])) return 'undo';
  if (hasPhrase(text, ['place it', 'place the order', 'place my order', 'home location', 'ghar pe bhej do', 'ghar bhej do', 'ghar pe mangwa do', 'deliver it', 'deliver to my home', 'deliver at home', 'order it', 'order de do'])) return 'confirm_order';
  if (hasPhrase(text, ['confirm', 'confirm order', 'place order', 'place the order', 'place my order', 'order place kar do', 'order kar do', 'order confirm', 'haan order', 'yes place'])) return 'confirm_order';
  if (hasPhrase(text, ['cancel order', 'cancel the order', 'cancel my order', 'order cancel', 'cancel kar do', 'cancel', 'nahi chahiye order'])) return 'cancel_order';
  if (hasPhrase(text, ['clear cart', 'clear the cart', 'empty cart', 'empty the cart', 'sab hata do', 'sab kuch hata do', 'cart khali kar do', 'remove everything', 'remove all'])) return 'clear_cart';
  if (hasPhrase(text, ['checkout', 'check out', 'thats all', 'that is all', 'bas itna', 'bas yahi', 'ho gaya', 'done', 'order summary', 'summary', 'proceed', 'finish'])) return 'checkout';
  if (hasPhrase(text, ['whats in my cart', 'what is in my cart', 'read cart', 'read my cart', 'cart batao', 'cart parho', 'cart sunao', 'my cart', 'repeat', 'dobara bolo', 'kya hai cart', 'total kya', 'whats the total', 'what is the total', 'total batao', 'full money', 'full amount', 'total money', 'the total', 'total kitna', 'kitna bill', 'bill', 'kitne paise', 'how much money', 'how much is my order', 'how much do i pay'])) return 'read_cart';
  if (hasPhrase(text, ['help', 'madad', 'what can i say', 'kya bol sakta'])) return 'help';
  return null;
}

function readNumber(tok, prev, next) {
  if (/^\d+$/.test(tok)) return parseInt(tok, 10);
  if (tok === 'do') {
    if (prev && DO_VERB_PREFIX.has(prev)) return null; // "add kar do" / "hata do"
    if (!next) return null; // sentence-final "do" is the verb
    return 2;
  }
  if (tok === 'a' || tok === 'an') return next ? 1 : null;
  const n = NUMBER_WORDS[tok];
  return n === undefined ? null : n;
}

function parseClause(clause, ctx, inheritedType) {
  const toks = tokens(clause);
  if (toks.length === 0) return null;

  let type = null;
  const numbers = [];
  const itemWords = [];
  let pronoun = false;
  let sawToOrKo = false;

  toks.forEach((t, i) => {
    const prev = toks[i - 1];
    const next = toks[i + 1];
    const n = readNumber(t, prev, next);
    if (n !== null) {
      numbers.push({ n, afterTo: sawToOrKo });
      return;
    }
    if (REMOVE_WORDS.has(t)) type = 'remove';
    else if (SET_WORDS.has(t)) { if (type !== 'remove') type = 'set_quantity'; }
    else if (ADD_WORDS.has(t)) { if (!type) type = 'add'; }
    else if (PRONOUNS.has(t)) pronoun = true;
    else if (t === 'to' || t === 'ko') sawToOrKo = true;
    else if (t === 'do' || FILLER.has(t)) { /* skip */ }
    else itemWords.push(t);
  });

  // "fries ek kar do": a number plus "kar do" with an item already in the cart means "set".
  const itemText = itemWords.join(' ');
  if (!type && numbers.length && /\b(kar ?do|karo|kar dein|kardein)\b/.test(normalize(clause))) type = 'set_quantity_or_add';
  let implicit = false;
  if (!type && itemText && inheritedType) {
    type = inheritedType; // "add fries and a cola": the second clause shares the verb
  } else if (!type && itemText) {
    type = 'add';
    implicit = true;
  }
  if (!type && numbers.length && pronoun) type = 'set_quantity';
  if (!type) return null;

  // No verb and nothing on the menu matches ("the weather is nice"): not an order.
  if (implicit) {
    const items = ctx.restaurant ? ctx.restaurant.items : (ctx.allRestaurants || []).flatMap((r) => r.items);
    if (items.length && matchItem(itemText, items).status === 'none') return null;
  }

  const action = { type, itemId: null, itemText, quantity: null };
  // "add to cart", "make it two", "isko hata do": no item named, so use the last/selected item.
  if (!itemText && ctx.lastItemId) action.itemId = ctx.lastItemId;
  if (!itemText && !action.itemId) return null;

  if (type === 'set_quantity' || type === 'set_quantity_or_add') {
    const after = numbers.filter((x) => x.afterTo);
    const pick = after.length ? after[after.length - 1] : numbers[numbers.length - 1];
    action.quantity = pick ? pick.n : null;
  } else {
    action.quantity = numbers.length ? numbers[0].n : null;
  }
  return action;
}

// ---------- App commands: navigation, settings, menu reading ----------

function detectCommand(text, ctx) {
  if (hasPhrase(text, ['repeat', 'say that again', 'say again', 'dobara bolo', 'phir se bolo', 'kya kaha'])) return { intent: 'repeat' };
  if (hasPhrase(text, ['read the results', 'results again', 'options again', 'options dobara', 'results dobara', 'read the options'])) return { intent: 'read_results' };
  if (hasPhrase(text, ['save this location', 'save my location', 'set my home', 'set home', 'this is my home', 'yeh mera ghar', 'ye mera ghar', 'current location as home', 'save as home'])) return { intent: 'set_home' };

  const setting = (name, value) => ({ intent: 'set_setting', setting: { name, value } });
  if (hasPhrase(text, ['speak slower', 'talk slower', 'slowly', 'ahista', 'aahista', 'slow down'])) return setting('speech_rate', 'slower');
  if (hasPhrase(text, ['speak faster', 'talk faster', 'jaldi bolo', 'faster'])) return setting('speech_rate', 'faster');
  if (hasPhrase(text, ['stop talking', 'stop speaking', 'mute', 'awaz band', 'chup', 'dont speak'])) return setting('speak_replies', 'off');
  if (hasPhrase(text, ['start talking', 'speak replies', 'unmute', 'awaz on', 'talk to me'])) return setting('speak_replies', 'on');
  if (hasPhrase(text, ['bigger text', 'larger text', 'big text', 'text bara', 'font bara'])) return setting('large_text', 'on');
  if (hasPhrase(text, ['smaller text', 'normal text', 'text chota'])) return setting('large_text', 'off');
  if (hasPhrase(text, ['turn off animations', 'stop animations', 'reduce motion', 'no animations', 'animation band'])) return setting('reduce_motion', 'on');
  if (hasPhrase(text, ['turn on animations', 'show animations', 'animation on'])) return setting('reduce_motion', 'off');

  const nav = (target) => ({ intent: 'navigate', navigate: { target } });
  if (hasPhrase(text, ['go back', 'back jao', 'wapis jao', 'peeche jao', 'previous screen'])) return nav('back');
  if (hasPhrase(text, ['go home', 'home screen', 'main screen', 'start screen', 'home pe jao', 'all restaurants', 'show restaurants', 'restaurants dikhao'])) return nav('home');
  if (hasPhrase(text, ['past orders', 'order history', 'previous orders', 'old orders', 'purane orders', 'my orders'])) return nav('orders');
  if (hasPhrase(text, ['open settings', 'settings kholo', 'go to settings', 'settings'])) return nav('settings');
  if (hasPhrase(text, ['open cart', 'open my cart', 'show cart', 'show my cart', 'cart dikhao', 'cart kholo', 'go to cart', 'view cart'])) return nav('cart');

  if (hasPhrase(text, ['read the menu', 'read menu', 'whats on the menu', 'what is on the menu', 'what do they have', 'what do you have', 'menu sunao', 'menu batao', 'menu parho', 'kya kya hai', 'what drinks', 'what sides', 'what burgers'])) {
    const cat = (text.match(/\b(drinks?|sides?|burgers?|pizzas?|rice|curr(?:y|ies)|bread)\b/) || [])[1] || null;
    return { intent: 'read_menu', menuCategory: cat };
  }
  if (hasPhrase(text, ['show the menu', 'show menu', 'menu dikhao', 'menu pe jao', 'open the menu', 'open menu'])) return nav('menu');

  // "open Burger Point", "Desi Dhaba kholo"
  if (hasPhrase(text, ['open', 'kholo', 'khol do', 'go to', 'le chalo', 'chalo'])) {
    for (const r of ctx.allRestaurants || []) {
      const words = tokens(r.name).filter((w) => w.length > 3 && !GENERIC_VENDOR_WORDS.has(w));
      if (words.length && words.every((w) => tokens(text).some((t) => closeTokens(t, w)))) return { intent: 'open_restaurant', restaurantName: r.name };
    }
  }
  return null;
}

function maxPriceIn(text) {
  const m = text.match(/\b(?:under|below|less than|within|se kam|tak)\s*(?:rs|rupees)?\s*(\d{2,5})\b/) || text.match(/\b(\d{2,5})\s*(?:rs|rupees)?\s*(?:se kam|tak|ke andar)\b/);
  return m ? parseInt(m[1], 10) : null;
}

// ---------- Discovery: search, select, ask_info ----------

const SEARCH_WORDS = ['find', 'search', 'show', 'show me', 'tell me', 'suggest', 'recommend', 'dikhao', 'dikha do', 'batao', 'bata do', 'near', 'nearby', 'my area', 'around', 'paas', 'qareeb', 'kahan', 'where', 'options', 'list'];
const SELECT_WORDS = ['select', 'choose', 'pick', 'go with', 'le lo', 'lelo', 'wala', 'wali', 'one', 'option', 'cheapest', 'cheap', 'sasta', 'sasti', 'fastest', 'fast', 'quick', 'jaldi', 'top rated', 'highest rated', 'best rated', 'best one', 'nearest', 'closest'];
const INFO_TOPICS = [
  ['vendor', ['name', 'vendor', 'restaurant', 'shop', 'dukan', 'kaun', 'who']],
  ['rating', ['rating', 'rated', 'stars', 'reviews', 'review']],
  ['discount', ['discount', 'deal', 'deals', 'offer', 'offers', 'promo', 'sale', 'off']],
  ['delivery_time', ['how long', 'kitni der', 'kitna time', 'delivery time', 'kab tak', 'minutes', 'when will']],
  ['distance', ['how far', 'kitna door', 'distance']],
  ['delivery_fee', ['delivery fee', 'delivery charges', 'delivery charge']],
  ['price', ['price', 'kitne ka', 'kitne ki', 'cost', 'qeemat']]
];

function sizeIn(text) {
  if (hasPhrase(text, ['large', 'big', 'bara', 'bada', 'bari', 'badi', 'large size'])) return 'large';
  if (hasPhrase(text, ['small', 'regular', 'chota', 'choti', 'normal'])) return 'regular';
  return null;
}

function criteriaIn(text) {
  const c = [];
  if (hasPhrase(text, ['cheap', 'cheapest', 'sasta', 'sasti', 'sab se sasta', 'lowest price', 'kam qeemat'])) c.push('cheapest');
  if (hasPhrase(text, ['fast', 'fastest', 'fast delivery', 'quick', 'quickest', 'jaldi', 'jaldi wala'])) c.push('fastest');
  if (hasPhrase(text, ['top rated', 'highest rated', 'best rated', 'best', 'achi rating', 'good rating'])) c.push('top_rated');
  if (hasPhrase(text, ['nearest', 'closest', 'qareeb', 'qareebi'])) c.push('nearest');
  return c;
}

function foodQuery(text, restaurants) {
  const words = tokens(text).filter((t) => t.length > 2);
  const food = new Set();
  for (const r of restaurants || []) {
    for (const item of r.items) {
      const itemWords = tokens([item.name, ...(item.tags || []), ...(item.aliases || [])].join(' '));
      for (const w of words) {
        if (FOOD_IGNORE.has(w)) continue;
        if (itemWords.some((iw) => closeTokens(w, iw))) food.add(w);
      }
    }
  }
  return [...food].join(' ');
}
const FOOD_IGNORE = new Set(['large', 'big', 'bara', 'bada', 'small', 'regular', 'the', 'and', 'with', 'one', 'near', 'area']);

function detectDiscovery(text, ctx) {
  const hasAddVerb = tokens(text).some((t) => ADD_WORDS.has(t) || REMOVE_WORDS.has(t));
  if (hasAddVerb) return null;

  const topics = INFO_TOPICS.filter(([, words]) => hasPhrase(text, words)).map(([topic]) => topic);
  const isQuestion = /\b(what|whats|which|is there|are there|any|kya|kitni|kitna|kitne|how|kaun|tell me|batao|bata do)\b/.test(text);
  if (topics.length && (isQuestion || topics.length > 1) && (ctx.selected || ctx.restaurant)) {
    return { intent: 'ask_info', info: { topics } };
  }

  const results = ctx.results || [];
  const query = foodQuery(text, ctx.allRestaurants);
  // "sasta pizza dikhao" after a burger search is a new search, not a choice among burgers.
  const qWords = tokens(query);
  const resultsCoverQuery = !query || results.some((o) => tokens(o.itemName).some((w) => qWords.some((q) => closeTokens(q, w))));
  const explicitSearch = query && hasPhrase(text, SEARCH_WORDS) && !hasPhrase(text, ['select', 'choose', 'pick', 'go with', 'le lo', 'lelo']);
  if (results.length && resultsCoverQuery && !explicitSearch && hasPhrase(text, SELECT_WORDS)) {
    let index = null;
    for (const t of tokens(text)) if (t in ORDINALS) index = ORDINALS[t];
    if (index === null) {
      const m = matchVendor(text, results);
      if (m >= 0) index = m;
    }
    return { intent: 'select', select: { index, criteria: criteriaIn(text), size: sizeIn(text) } };
  }

  if (query && (hasPhrase(text, SEARCH_WORDS) || !resultsCoverQuery || /\b(good|best|acha|ache|achay|cheap|sasta|sasti|fastest)\b/.test(text))) {
    {
      const c = criteriaIn(text);
      const sortBy = c.includes('cheapest') ? 'price' : c.includes('fastest') ? 'delivery' : 'rating';
      const goodOnly = /\b(good|best|acha|ache|achay|achi|top)\b/.test(text);
      return { intent: 'search', search: { query, size: sizeIn(text), maxPrice: maxPriceIn(text), sortBy, goodOnly } };
    }
  }
  return null;
}

const GENERIC_VENDOR_WORDS = new Set(['burger', 'burgers', 'pizza', 'pizzas', 'food', 'foods', 'kitchen', 'house', 'cafe']);
function matchVendor(text, results) {
  const t = tokens(text);
  return results.findIndex((o) =>
    tokens(o.restaurantName).some((w) => w.length > 3 && !GENERIC_VENDOR_WORDS.has(w) && t.some((x) => closeTokens(x, w)))
  );
}

/**
 * Same output shape as the language model:
 * { intent, actions: [{ type, itemId, itemText, quantity }], language, source }
 */
function interpretWithRules(transcript, ctx = {}) {
  const text = normalize(transcript);
  const urduHints = /\b(kar|do|hata|aur|mujhe|chahiye|daal|wala|wali|ko|se|nikal|ek|teen|bas|karo|hai)\b/;
  const language = urduHints.test(text) ? 'mixed' : 'english';

  const intent = detectIntent(text);
  const hasVerb = tokens(text).some((t) => ADD_WORDS.has(t) || REMOVE_WORDS.has(t) || SET_WORDS.has(t));
  // "add to cart and tell me the full money": a cart change plus a request for the total.
  const TOTAL_PHRASES = ['full money', 'full amount', 'total money', 'the total', 'total kitna', 'kitna bill', 'bill', 'kitne paise', 'how much money', 'how much is my order', 'how much do i pay', 'whats the total', 'what is the total', 'total batao'];
  const readTotal = hasVerb && hasPhrase(text, TOTAL_PHRASES);

  if (!hasVerb || !tokens(text).some((t) => ADD_WORDS.has(t) || REMOVE_WORDS.has(t))) {
    const command = detectCommand(text, ctx);
    if (command && !(intent && ['confirm_order', 'cancel_order', 'undo', 'clear_cart', 'checkout'].includes(intent))) {
      return { ...command, actions: [], language, source: 'rules' };
    }
  }

  const discovery = detectDiscovery(text, ctx);
  if (discovery && !(intent && intent !== 'read_cart')) return { ...discovery, actions: [], language, source: 'rules' };
  // "add fries to my cart" mentions the cart but is an edit, not a request to read it.
  if (intent && !(intent === 'read_cart' && hasVerb)) {
    return { intent, actions: [], language, source: 'rules' };
  }

  const clauses = text.split(/\b(?:aur|and|then|phir|plus|also)\b|,|\./).map((c) => c.trim()).filter(Boolean);
  const actions = [];
  let prevType = null;
  for (const c of clauses) {
    if (readTotal && hasPhrase(c, TOTAL_PHRASES)) continue; // that clause asks for the total
    const a = parseClause(c, ctx, prevType);
    if (a) {
      actions.push(a);
      if (a.type !== 'set_quantity_or_add') prevType = a.type;
    }
  }
  if (actions.length) return { intent: 'modify_cart', actions, readTotal, language, source: 'rules' };
  return { intent: intent || 'unknown', actions: [], language, source: 'rules' };
}

module.exports = { interpretWithRules };
