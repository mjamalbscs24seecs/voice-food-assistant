// Mock vendors around NUST H-12, Islamabad, with ratings, delivery times and discounts.
// Prices are in PKR. Large sizes are separate items with size: 'large'.
// "aliases" are extra words people might say (English, Roman Urdu). "tags" group items for search.
// All vendors are fictional. This academic prototype is not affiliated with Foodpanda.

const burger = (id, name, price, extra = {}) => ({ _id: id, name, price, category: 'Burgers', tags: ['burger'], size: 'regular', aliases: [], available: true, ...extra });
const large = (id, name, price, extra = {}) => ({ _id: id, name: `Large ${name}`, price, category: 'Burgers', tags: ['burger'], size: 'large', aliases: [`${name.toLowerCase()} large`, `bara ${name.toLowerCase()}`, `bada ${name.toLowerCase()}`], available: true, ...extra });

module.exports = [
  {
    _id: 'burger-point',
    name: 'Burger Point',
    area: 'G-13 Markaz',
    cuisine: 'Fast food',
    location: { lat: 33.652, lng: 72.964 },
    rating: 4.3,
    ratingCount: 1240,
    prepMinutes: 15,
    deliveryFee: 99,
    discounts: [{ type: 'percent', value: 20, minOrder: 1000, maxOff: 300, text: '20% off orders above 1000 rupees, up to 300 rupees off' }],
    items: [
      burger('bp-zinger', 'Zinger Burger', 550, { aliases: ['zinger'] }),
      large('bp-zinger-l', 'Zinger Burger', 720),
      burger('bp-beef', 'Beef Burger', 650, { aliases: ['beef'] }),
      large('bp-beef-l', 'Beef Burger', 850),
      burger('bp-chicken', 'Chicken Burger', 450),
      { _id: 'bp-fries', name: 'Fries', price: 250, category: 'Sides', tags: ['fries'], aliases: ['french fries', 'chips'], available: true },
      { _id: 'bp-nuggets', name: 'Chicken Nuggets', price: 400, category: 'Sides', tags: ['nuggets'], aliases: ['nuggets'], available: true },
      { _id: 'bp-wings', name: 'Hot Wings', price: 480, category: 'Sides', tags: ['wings'], aliases: ['wings'], available: false },
      { _id: 'bp-cola', name: 'Cola', price: 150, category: 'Drinks', tags: ['drink'], aliases: ['coke', 'pepsi', 'soft drink', 'drink', 'cold drink'], available: true },
      { _id: 'bp-water', name: 'Mineral Water', price: 100, category: 'Drinks', tags: ['drink'], aliases: ['water', 'pani'], available: true }
    ]
  },
  {
    _id: 'grill-street',
    name: 'Grill Street Burgers',
    area: 'H-13',
    cuisine: 'Gourmet burgers',
    location: { lat: 33.635, lng: 72.98 },
    rating: 4.6,
    ratingCount: 860,
    prepMinutes: 22,
    deliveryFee: 149,
    discounts: [],
    items: [
      burger('gs-smash', 'Smash Burger', 790, { aliases: ['smash'] }),
      large('gs-smash-l', 'Smash Burger', 990),
      burger('gs-crispy', 'Crispy Chicken Burger', 690, { aliases: ['crispy'] }),
      large('gs-crispy-l', 'Crispy Chicken Burger', 880),
      { _id: 'gs-fries', name: 'Loaded Fries', price: 450, category: 'Sides', tags: ['fries'], aliases: ['fries'], available: true },
      { _id: 'gs-shake', name: 'Chocolate Shake', price: 420, category: 'Drinks', tags: ['drink', 'shake'], aliases: ['shake'], available: true }
    ]
  },
  {
    _id: 'zinger-shack',
    name: 'Zinger Shack',
    area: 'H-12, near NUST gate 1',
    cuisine: 'Fast food',
    location: { lat: 33.644, lng: 72.989 },
    rating: 3.8,
    ratingCount: 310,
    prepMinutes: 10,
    deliveryFee: 49,
    discounts: [{ type: 'percent', value: 10, minOrder: 0, maxOff: 150, text: '10% off every order, up to 150 rupees off' }],
    items: [
      burger('zs-zinger', 'Zinger Burger', 480, { aliases: ['zinger'] }),
      large('zs-zinger-l', 'Zinger Burger', 650),
      burger('zs-tower', 'Tower Burger', 620, { aliases: ['tower'] }),
      large('zs-tower-l', 'Tower Burger', 790),
      { _id: 'zs-fries', name: 'Fries', price: 200, category: 'Sides', tags: ['fries'], aliases: ['chips'], available: true },
      { _id: 'zs-cola', name: 'Cola', price: 120, category: 'Drinks', tags: ['drink'], aliases: ['coke', 'pepsi', 'drink', 'cold drink'], available: true }
    ]
  },
  {
    _id: 'smash-point',
    name: 'Smash Point',
    area: 'E-11',
    cuisine: 'Burgers',
    location: { lat: 33.698, lng: 72.975 },
    rating: 4.1,
    ratingCount: 540,
    prepMinutes: 12,
    deliveryFee: 79,
    discounts: [{ type: 'free_delivery', value: 0, minOrder: 800, text: 'Free delivery on orders above 800 rupees' }],
    items: [
      burger('sp-classic', 'Classic Beef Burger', 600, { aliases: ['classic'] }),
      large('sp-classic-l', 'Classic Beef Burger', 780),
      burger('sp-chicken', 'Chicken Burger', 520),
      { _id: 'sp-fries', name: 'Fries', price: 220, category: 'Sides', tags: ['fries'], aliases: ['chips'], available: true }
    ]
  },
  {
    _id: 'desi-dhaba',
    name: 'Desi Dhaba',
    area: 'G-11 Markaz',
    cuisine: 'Pakistani',
    location: { lat: 33.669, lng: 73.001 },
    rating: 4.4,
    ratingCount: 2100,
    prepMinutes: 25,
    deliveryFee: 99,
    discounts: [],
    items: [
      { _id: 'dd-chk-biryani', name: 'Chicken Biryani', price: 450, category: 'Rice', tags: ['biryani', 'rice'], aliases: [], available: true },
      { _id: 'dd-beef-biryani', name: 'Beef Biryani', price: 550, category: 'Rice', tags: ['biryani', 'rice'], aliases: [], available: true },
      { _id: 'dd-karahi', name: 'Chicken Karahi', price: 1400, category: 'Curries', tags: ['karahi', 'curry'], aliases: ['karahi', 'kadai'], available: true },
      { _id: 'dd-daal', name: 'Daal Mash', price: 400, category: 'Curries', tags: ['daal', 'curry'], aliases: ['daal', 'dal'], available: true },
      { _id: 'dd-naan', name: 'Naan', price: 40, category: 'Bread', tags: ['bread'], aliases: ['nan', 'roti'], available: true },
      { _id: 'dd-raita', name: 'Raita', price: 80, category: 'Sides', tags: [], aliases: [], available: true },
      { _id: 'dd-lassi', name: 'Sweet Lassi', price: 200, category: 'Drinks', tags: ['drink'], aliases: ['lassi'], available: true }
    ]
  },
  {
    _id: 'pizza-corner',
    name: 'Pizza Corner',
    area: 'G-10 Markaz',
    cuisine: 'Pizza',
    location: { lat: 33.68, lng: 73.013 },
    rating: 4.0,
    ratingCount: 980,
    prepMinutes: 20,
    deliveryFee: 99,
    discounts: [{ type: 'flat', value: 200, minOrder: 2000, text: '200 rupees off orders above 2000 rupees' }],
    items: [
      { _id: 'pc-tikka', name: 'Chicken Tikka Pizza', price: 1200, category: 'Pizza', tags: ['pizza'], size: 'regular', aliases: ['tikka pizza'], available: true },
      { _id: 'pc-tikka-l', name: 'Large Chicken Tikka Pizza', price: 1800, category: 'Pizza', tags: ['pizza'], size: 'large', aliases: ['bara tikka pizza'], available: true },
      { _id: 'pc-fajita', name: 'Fajita Pizza', price: 1250, category: 'Pizza', tags: ['pizza'], size: 'regular', aliases: ['fajita'], available: true },
      { _id: 'pc-veg', name: 'Veggie Pizza', price: 1000, category: 'Pizza', tags: ['pizza'], size: 'regular', aliases: ['vegetable pizza', 'veg pizza'], available: true },
      { _id: 'pc-garlic', name: 'Garlic Bread', price: 350, category: 'Sides', tags: ['bread'], aliases: [], available: true },
      { _id: 'pc-pepsi', name: 'Pepsi', price: 150, category: 'Drinks', tags: ['drink'], aliases: ['cola', 'coke', 'soft drink', 'drink', 'cold drink'], available: true }
    ]
  }
];

// Default user location (NUST H-12) when the phone has no GPS fix, e.g. on an emulator.
module.exports.DEFAULT_LOCATION = { lat: 33.6425, lng: 72.993, label: 'NUST H-12, Islamabad' };
