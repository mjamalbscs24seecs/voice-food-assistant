// Finding food near the user, choosing among results, and answering questions about a vendor.
const { tokens, closeTokens } = require('./text');
const { DEFAULT_LOCATION } = require('../data/menu');

const SEARCH_RADIUS_KM = Number(process.env.SEARCH_RADIUS_KM || 10);
const MAX_RESULTS = 20;

function distanceKm(a, b) {
  const R = 6371;
  const toRad = (d) => (d * Math.PI) / 180;
  const dLat = toRad(b.lat - a.lat);
  const dLng = toRad(b.lng - a.lng);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(a.lat)) * Math.cos(toRad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}

/** Estimated delivery time: kitchen time + about 3 minutes per km + 5 minutes handover. */
function etaMinutes(restaurant, km) {
  return Math.round((restaurant.prepMinutes || 20) + km * 3 + 5);
}

function bestDiscountText(restaurant) {
  const d = (restaurant.discounts || [])[0];
  return d ? d.text : null;
}

function toOption(restaurant, item, location) {
  const km = restaurant.location ? distanceKm(location, restaurant.location) : 0;
  return {
    restaurantId: restaurant._id,
    restaurantName: restaurant.name,
    area: restaurant.area || '',
    itemId: item._id,
    itemName: item.name,
    size: item.size || 'regular',
    price: item.price,
    rating: restaurant.rating ?? null,
    ratingCount: restaurant.ratingCount ?? 0,
    distanceKm: Math.round(km * 10) / 10,
    etaMinutes: etaMinutes(restaurant, km),
    deliveryFee: restaurant.deliveryFee ?? 0,
    discountText: bestDiscountText(restaurant)
  };
}

const FOOD_STOP = new Set(['good', 'best', 'nice', 'acha', 'ache', 'achay', 'achi', 'tasty', 'some', 'any', 'food', 'khana', 'near', 'nearby', 'area', 'my', 'me', 'in', 'around', 'paas', 'qareeb', 'the', 'a', 'large', 'big', 'bara', 'bada', 'small', 'cheap', 'sasta', 'sasti']);

/** Number of query words that appear in the item's name, category, tags or aliases. */
function matchScore(item, qTokens) {
  const words = [item.name, item.category, ...(item.tags || []), ...(item.aliases || [])].join(' ');
  const itemTokens = tokens(words);
  return qTokens.filter((q) => itemTokens.some((t) => closeTokens(q, t))).length;
}

/**
 * search: { query, size, maxPrice, sortBy: 'rating'|'price'|'delivery', goodOnly }
 * Returns { options, reply }.
 */
function search(restaurants, location, s = {}) {
  const loc = location && Number.isFinite(location.lat) ? location : DEFAULT_LOCATION;
  const qTokens = tokens(s.query || '').filter((t) => !FOOD_STOP.has(t));
  const label = s.query ? s.query.trim() : 'food';
  if (!qTokens.length) {
    return { options: [], reply: 'What would you like to eat? For example, say: find good burgers near me.' };
  }

  // Keep only the items that match the most query words ("zinger burger" -> zingers, not all burgers).
  let scored = [];
  for (const r of restaurants) {
    if (r.location && distanceKm(loc, r.location) > SEARCH_RADIUS_KM) continue;
    for (const item of r.items) {
      if (item.available === false) continue;
      const score = matchScore(item, qTokens);
      if (score > 0) scored.push({ score, option: toOption(r, item, loc) });
    }
  }
  const top = Math.max(0, ...scored.map((x) => x.score));
  let options = scored.filter((x) => x.score === top).map((x) => x.option);
  if (s.size) options = options.filter((o) => o.size === s.size);
  if (s.maxPrice) options = options.filter((o) => o.price <= s.maxPrice);
  const allCount = options.length;
  if (s.goodOnly) {
    const good = options.filter((o) => (o.rating ?? 0) >= 4.0);
    if (good.length) options = good;
  }

  const sorters = {
    price: (a, b) => a.price - b.price || b.rating - a.rating,
    delivery: (a, b) => a.etaMinutes - b.etaMinutes || b.rating - a.rating,
    rating: (a, b) => b.rating - a.rating || a.price - b.price
  };
  options.sort(sorters[s.sortBy] || sorters.rating);
  options = options.slice(0, MAX_RESULTS);

  if (!options.length) {
    return { options, reply: allCount ? `I couldn't find ${label} that match all of that near you.` : `Sorry, I couldn't find ${label} near you.` };
  }

  // Speak the top 3 vendors, one line each, with their cheapest matching item.
  const byVendor = [];
  for (const o of options) {
    if (!byVendor.find((v) => v.restaurantId === o.restaurantId)) byVendor.push(o);
  }
  const vendorCount = byVendor.length;
  const spoken = byVendor.slice(0, 3).map((v, i) => {
    const from = Math.min(...options.filter((o) => o.restaurantId === v.restaurantId).map((o) => o.price));
    return `${i + 1}. ${v.restaurantName}, rated ${v.rating}, about ${v.etaMinutes} minutes, from ${from} rupees${v.discountText ? ', has a discount' : ''}.`;
  });
  const sortWord = s.sortBy === 'price' ? 'Cheapest first' : s.sortBy === 'delivery' ? 'Fastest first' : 'Top rated first';
  const reply =
    `I found ${options.length} options for ${label} from ${vendorCount} ${vendorCount === 1 ? 'place' : 'places'} near you. ${sortWord}: ` +
    `${spoken.join(' ')} You can say, for example, select the cheapest large one with fast delivery.`;
  return { options, reply };
}

/** Rebuilds options from ids the app sends back, so prices and ratings always come from the database. */
function rebuildOptions(restaurants, location, refs = []) {
  const loc = location && Number.isFinite(location.lat) ? location : DEFAULT_LOCATION;
  const out = [];
  for (const ref of refs || []) {
    const r = restaurants.find((x) => x._id === ref.restaurantId);
    const item = r && r.items.find((i) => i._id === ref.itemId);
    if (item) out.push(toOption(r, item, loc));
  }
  return out;
}

/**
 * select: { index, criteria: ['cheapest'|'fastest'|'top_rated'|'nearest'], size }
 * Picks one option. Several criteria are balanced by normalising each to 0..1 and adding them.
 */
function select(options, sel = {}) {
  if (!options.length) return { option: null, reply: 'Search first, for example: find good burgers near me.' };
  if (Number.isInteger(sel.index)) {
    const o = sel.index < 0 ? options[options.length - 1] : options[sel.index];
    if (!o) return { option: null, reply: `There are only ${options.length} results.` };
    return { option: o, reply: describeSelection(o, []) };
  }
  let pool = options;
  if (sel.size) {
    const sized = options.filter((o) => o.size === sel.size);
    if (!sized.length) return { option: null, reply: `None of these results come in a ${sel.size} size.` };
    pool = sized;
  }
  const criteria = (sel.criteria && sel.criteria.length ? sel.criteria : ['top_rated']).filter((c) =>
    ['cheapest', 'fastest', 'top_rated', 'nearest'].includes(c)
  );
  const key = { cheapest: (o) => o.price, fastest: (o) => o.etaMinutes, nearest: (o) => o.distanceKm, top_rated: (o) => -(o.rating ?? 0) };
  const norm = (c, o) => {
    const vals = pool.map(key[c]);
    const min = Math.min(...vals);
    const max = Math.max(...vals);
    return max === min ? 0 : (key[c](o) - min) / (max - min);
  };
  let best = pool[0];
  let bestScore = Infinity;
  for (const o of pool) {
    const score = criteria.reduce((s, c) => s + norm(c, o), 0);
    if (score < bestScore || (score === bestScore && o.rating > best.rating)) {
      best = o;
      bestScore = score;
    }
  }
  return { option: best, reply: describeSelection(best, criteria, sel.size) };
}

function describeSelection(o, criteria, size) {
  const why = [];
  if (criteria.includes('cheapest')) why.push('cheapest');
  if (criteria.includes('fastest')) why.push('fastest to deliver');
  if (criteria.includes('top_rated')) why.push('best rated');
  if (criteria.includes('nearest')) why.push('nearest');
  const reason = why.length ? `Best match for ${why.join(' and ')}${size ? `, ${size} size` : ''}: ` : 'Selected: ';
  return (
    `${reason}${o.itemName} from ${o.restaurantName}, ${o.price} rupees, about ${o.etaMinutes} minutes, rated ${o.rating} stars. ` +
    `${o.discountText ? `Discount: ${o.discountText}.` : 'No discount right now.'} Say add to cart to order it.`
  );
}

/** Answers "what is the vendor's name / rating / is there any discount / how long". */
function answerInfo(topics, restaurant, option, totals) {
  if (!restaurant) return 'Please search or choose a restaurant first.';
  const parts = [];
  const want = new Set(topics && topics.length ? topics : ['vendor', 'rating']);
  if (want.has('vendor')) parts.push(`The vendor is ${restaurant.name}${restaurant.area ? `, in ${restaurant.area}` : ''}.`);
  if (want.has('rating')) {
    parts.push(restaurant.rating ? `It is rated ${restaurant.rating} out of 5 from ${restaurant.ratingCount} reviews.` : 'It has no rating yet.');
  }
  if (want.has('discount')) {
    const ds = restaurant.discounts || [];
    parts.push(ds.length ? `Yes: ${ds.map((d) => d.text).join('. ')}.` : `${restaurant.name} has no discount right now.`);
  }
  if (want.has('delivery_time') && option) parts.push(`Delivery takes about ${option.etaMinutes} minutes.`);
  if (want.has('distance') && option) parts.push(`It is about ${option.distanceKm} kilometres away.`);
  if (want.has('price') && option) parts.push(`${option.itemName} costs ${option.price} rupees.`);
  if (want.has('delivery_fee')) parts.push(`The delivery fee is ${restaurant.deliveryFee ?? 0} rupees.`);
  if (want.has('total') && totals) parts.push(totals.total ? `Your full total is ${totals.total} rupees.` : 'Your cart is empty.');
  return parts.join(' ') || `This is ${restaurant.name}.`;
}

module.exports = { search, select, rebuildOptions, answerInfo, distanceKm, etaMinutes, toOption };
