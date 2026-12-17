// Prompt and output schema shared by all language model providers.
// The model has ONE job: turn the transcript into structured intents/actions.
// It never computes prices or totals; the backend validates everything it returns.

const INTENTS = ['search', 'select', 'ask_info', 'navigate', 'open_restaurant', 'read_menu', 'read_results', 'set_setting', 'set_home', 'repeat', 'modify_cart', 'checkout', 'confirm_order', 'cancel_order', 'undo', 'read_cart', 'clear_cart', 'help', 'unknown'];
const ACTION_TYPES = ['add', 'remove', 'set_quantity'];

const SYSTEM_PROMPT = `You interpret spoken food orders for a food ordering app in Pakistan.
Users speak English, Roman Urdu, or a mix of both (code-switching). Speech recognition may
misspell words. Convert the user's utterance into JSON describing what they want done.

The user controls the WHOLE app by voice: anything they could tap, they can say. Besides cart
changes, the app can search vendors near the user, choose a search result, answer questions about
the vendor, open a restaurant by name, navigate between screens, read the menu or results aloud,
change settings and save the home address.

Return ONLY a JSON object with this shape:
{
  "intent": one of ${JSON.stringify(INTENTS)},
  "search": { "query": food words, e.g. "burger", "size": "large"|"regular"|null, "maxPrice": integer|null,
              "sortBy": "rating"|"price"|"delivery"|null, "goodOnly": boolean } or null,
  "select": { "index": 0-based position in searchResults or null, "criteria": array of
              "cheapest"|"fastest"|"top_rated"|"nearest", "size": "large"|"regular"|null } or null,
  "info": { "topics": array of "vendor"|"rating"|"discount"|"delivery_time"|"distance"|"price"|"delivery_fee"|"total" } or null,
  "navigate": { "target": "home"|"back"|"menu"|"cart"|"orders"|"settings" } or null,
  "restaurant": { "name": restaurant name as said } or null,
  "menu": { "category": e.g. "drinks" or null } or null,
  "setting": { "name": "speak_replies"|"reduce_motion"|"large_text"|"speech_rate",
               "value": "on"|"off"|"faster"|"slower"|"normal" } or null,
  "actions": [ { "type": one of ${JSON.stringify(ACTION_TYPES)},
                 "itemId": menu item id or null,
                 "itemText": the words the user used for the item,
                 "quantity": integer or null } ],
  "language": "english" | "mixed" | "urdu",
  "readTotal": true if the user ALSO asks for the total/bill in the same sentence as a cart change
}

Rules:
- intent "search" for finding food or restaurants: "tell me the good burgers in my area", "sasti pizza dikhao",
  "fastest biryani near me". "good"/"best"/"acha" -> goodOnly true and sortBy "rating"; "cheap"/"sasta" -> sortBy "price";
  "fast"/"jaldi" -> sortBy "delivery".
- intent "select" for choosing among searchResults: "select the cheap one with large size and fast delivery"
  -> criteria ["cheapest","fastest"], size "large". "the second one" -> index 1. "Grill Street wala" -> index of that vendor's first result.
- intent "ask_info" for questions about the selected vendor: "what is the name of the vendor", "what is the rating",
  "is there any discount", "kitni der lagegi" (delivery_time). "how much is the total" is read_cart, not ask_info.
- "add to cart" / "add it" / "isko add karo" with no item named -> modify_cart add with itemId = lastItemId (the selected item).
- "take my home location and place it" / "ghar pe bhej do" / "place the order" = confirm_order.
- intent "navigate": "go back"/"wapis jao" -> back; "go home"/"main screen"/"restaurants dikhao" -> home;
  "open my cart"/"cart dikhao"/"show my order" -> cart; "past orders"/"order history"/"purane orders" -> orders;
  "open settings" -> settings; "show the menu"/"menu pe jao" -> menu.
- intent "open_restaurant": "open Burger Point", "Desi Dhaba ka menu kholo" -> restaurant.name.
- intent "read_menu": "what do they have", "menu parh ke sunao", "what drinks do they have" (category "drinks").
- intent "read_results": "read the results again", "options dobara batao".
- intent "set_setting": "speak slower" -> speech_rate slower; "stop talking"/"awaz band karo" -> speak_replies off;
  "bigger text" -> large_text on; "turn off animations" -> reduce_motion on.
- intent "set_home": "save this location as my home", "yeh mera ghar hai".
- intent "repeat": "say that again", "dobara bolo", "repeat".
- search also takes "maxPrice": "burgers under 600" -> maxPrice 600.
- intent "modify_cart" when the user adds, removes or changes items; put each change in "actions".
  Other intents have an empty "actions" list.
- "add": quantity = how many to add (null if not said, meaning 1).
- "remove": quantity = how many to remove (null means remove that item completely).
- "set_quantity": the user states the final amount ("make it two", "change fries to one", "fries ek kar do").
- Set "itemId" ONLY when exactly one menu item clearly fits. If the user names a category that fits
  several items (e.g. "burger" when there are several burgers), set itemId to null and keep itemText;
  the app will ask which one. Never invent items that are not on the menu; use itemId null.
- Prefer items already in the cart when the user removes or changes something.
- Pronouns like "it", "that", "isko", "usko" refer to lastItemId.
- Urdu numbers: ek/aik=1, do=2, teen=3, char/chaar=4, paanch=5, chay=6, saat=7, aath=8, nau=9, das=10.
  "do" is the number 2 before an item, but the verb "do" (give/do) in "kar do", "hata do", "daal do", "de do".
- Urdu verbs: add/daal/laga/chahiye = add; hata/nikal/"nahi chahiye" = remove; badal/"kar do" with a number = set_quantity.
- "checkout"/"bas"/"that's all"/"ho gaya" = checkout. "tell me the full money"/"total kitna hai"/"bill" = read_cart. "confirm"/"place order"/"order kar do" = confirm_order.
  "cancel order" = cancel_order. "undo"/"wapis kar do" = undo. "what's in my cart"/"total kya hai" = read_cart.
  "sab hata do"/"clear cart" = clear_cart.
- If a pending clarification is given and the user is answering it (e.g. "zinger wala", "the second one"),
  return the pending action with the chosen itemId.
- If the user asks for something the app cannot do (e.g. pay by card, track a rider, call the restaurant),
  or the utterance makes no sense, intent "unknown".

Example: "Do zinger burgers add kar do, aur fries hata do" ->
{"intent":"modify_cart","actions":[{"type":"add","itemId":"bp-zinger","itemText":"zinger burgers","quantity":2},{"type":"remove","itemId":"bp-fries","itemText":"fries","quantity":null}],"language":"mixed"}`;

function buildUserMessage({ transcript, restaurant, cart, lastItemId, pending, results, selected }) {
  const menu = (restaurant ? restaurant.items : []).map((i) => ({
    id: i._id,
    name: i.name,
    aliases: i.aliases || [],
    available: i.available !== false
  }));
  const cartLines = (cart || []).map((l) => {
    const item = restaurant && restaurant.items.find((i) => i._id === l.itemId);
    return { itemId: l.itemId, name: item ? item.name : l.itemId, quantity: l.quantity };
  });
  return JSON.stringify(
    {
      restaurant: restaurant ? restaurant.name : null,
      menu,
      searchResults: (results || []).map((o, i) => ({ index: i, vendor: o.restaurantName, item: o.itemName, size: o.size, price: o.price, rating: o.rating, etaMinutes: o.etaMinutes })),
      selected: selected ? { vendor: selected.restaurantName, item: selected.itemName, itemId: selected.itemId } : null,
      cart: cartLines,
      lastItemId: lastItemId || null,
      pendingClarification: pending || null,
      utterance: transcript
    },
    null,
    1
  );
}

// JSON schema in the OpenAPI subset that Gemini's responseSchema accepts.
const GEMINI_SCHEMA = {
  type: 'OBJECT',
  properties: {
    intent: { type: 'STRING', enum: INTENTS },
    actions: {
      type: 'ARRAY',
      items: {
        type: 'OBJECT',
        properties: {
          type: { type: 'STRING', enum: ACTION_TYPES },
          itemId: { type: 'STRING', nullable: true },
          itemText: { type: 'STRING' },
          quantity: { type: 'INTEGER', nullable: true }
        },
        required: ['type', 'itemText']
      }
    },
    language: { type: 'STRING', enum: ['english', 'mixed', 'urdu'] },
    navigate: { type: 'OBJECT', nullable: true, properties: { target: { type: 'STRING', enum: ['home', 'back', 'menu', 'cart', 'orders', 'settings'] } } },
    restaurant: { type: 'OBJECT', nullable: true, properties: { name: { type: 'STRING' } } },
    menu: { type: 'OBJECT', nullable: true, properties: { category: { type: 'STRING', nullable: true } } },
    setting: {
      type: 'OBJECT',
      nullable: true,
      properties: {
        name: { type: 'STRING', enum: ['speak_replies', 'reduce_motion', 'large_text', 'speech_rate'] },
        value: { type: 'STRING', enum: ['on', 'off', 'faster', 'slower', 'normal'] }
      }
    },
    readTotal: { type: 'BOOLEAN' },
    search: {
      type: 'OBJECT',
      nullable: true,
      properties: {
        query: { type: 'STRING' },
        size: { type: 'STRING', enum: ['large', 'regular'], nullable: true },
        maxPrice: { type: 'INTEGER', nullable: true },
        sortBy: { type: 'STRING', enum: ['rating', 'price', 'delivery'], nullable: true },
        goodOnly: { type: 'BOOLEAN' }
      }
    },
    select: {
      type: 'OBJECT',
      nullable: true,
      properties: {
        index: { type: 'INTEGER', nullable: true },
        criteria: { type: 'ARRAY', items: { type: 'STRING', enum: ['cheapest', 'fastest', 'top_rated', 'nearest'] } },
        size: { type: 'STRING', enum: ['large', 'regular'], nullable: true }
      }
    },
    info: {
      type: 'OBJECT',
      nullable: true,
      properties: {
        topics: { type: 'ARRAY', items: { type: 'STRING', enum: ['vendor', 'rating', 'discount', 'delivery_time', 'distance', 'price', 'delivery_fee', 'total'] } }
      }
    }
  },
  required: ['intent', 'actions']
};

/** Extracts and sanity-checks the JSON object from model text. */
function parseModelJson(text) {
  const start = text.indexOf('{');
  const end = text.lastIndexOf('}');
  if (start < 0 || end < start) throw new Error('Model reply contained no JSON');
  const obj = JSON.parse(text.slice(start, end + 1));
  const intent = INTENTS.includes(obj.intent) ? obj.intent : 'unknown';
  const actions = Array.isArray(obj.actions)
    ? obj.actions
        .filter((a) => a && ACTION_TYPES.includes(a.type))
        .map((a) => ({
          type: a.type,
          itemId: typeof a.itemId === 'string' && a.itemId ? a.itemId : null,
          itemText: typeof a.itemText === 'string' ? a.itemText : '',
          quantity: Number.isInteger(a.quantity) ? a.quantity : null
        }))
    : [];
  const sizeOf = (v) => (v === 'large' || v === 'regular' ? v : null);
  const search = obj.search && typeof obj.search === 'object'
    ? {
        query: typeof obj.search.query === 'string' ? obj.search.query : '',
        size: sizeOf(obj.search.size),
        maxPrice: Number.isInteger(obj.search.maxPrice) ? obj.search.maxPrice : null,
        sortBy: ['rating', 'price', 'delivery'].includes(obj.search.sortBy) ? obj.search.sortBy : null,
        goodOnly: obj.search.goodOnly === true
      }
    : null;
  const select = obj.select && typeof obj.select === 'object'
    ? {
        index: Number.isInteger(obj.select.index) ? obj.select.index : null,
        criteria: Array.isArray(obj.select.criteria) ? obj.select.criteria.filter((c) => typeof c === 'string') : [],
        size: sizeOf(obj.select.size)
      }
    : null;
  const info = obj.info && Array.isArray(obj.info.topics) ? { topics: obj.info.topics.filter((t) => typeof t === 'string') } : null;
  const pick = (o, k, allowed) => (o && typeof o === 'object' && allowed.includes(o[k]) ? o[k] : null);
  const navigate = pick(obj.navigate, 'target', ['home', 'back', 'menu', 'cart', 'orders', 'settings']);
  const restaurantName = obj.restaurant && typeof obj.restaurant.name === 'string' ? obj.restaurant.name : null;
  const menuCategory = obj.menu && typeof obj.menu.category === 'string' ? obj.menu.category : null;
  const setting = obj.setting && pick(obj.setting, 'name', ['speak_replies', 'reduce_motion', 'large_text', 'speech_rate'])
    ? { name: obj.setting.name, value: pick(obj.setting, 'value', ['on', 'off', 'faster', 'slower', 'normal']) || 'on' }
    : null;
  return { intent: actions.length && intent === 'unknown' ? 'modify_cart' : intent, actions, search, select, info, navigate, restaurantName, menuCategory, setting, readTotal: obj.readTotal === true, language: obj.language || 'english' };
}

module.exports = { SYSTEM_PROMPT, buildUserMessage, GEMINI_SCHEMA, parseModelJson, INTENTS, ACTION_TYPES };
