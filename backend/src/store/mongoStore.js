// MongoDB (local or Atlas) store using Mongoose.
const mongoose = require('mongoose');

const itemSchema = new mongoose.Schema(
  {
    _id: String,
    name: { type: String, required: true },
    price: { type: Number, required: true, min: 0 },
    category: String,
    tags: [String],
    size: String,
    aliases: [String],
    available: { type: Boolean, default: true }
  },
  { _id: false }
);

const restaurantSchema = new mongoose.Schema({
  _id: String,
  name: { type: String, required: true },
  area: String,
  cuisine: String,
  location: { lat: Number, lng: Number },
  rating: Number,
  ratingCount: Number,
  prepMinutes: Number,
  deliveryFee: Number,
  discounts: [{ type: { type: String }, value: Number, minOrder: Number, maxOff: Number, text: String, _id: false }],
  items: [itemSchema]
});

const orderSchema = new mongoose.Schema(
  {
    deviceId: { type: String, index: true },
    restaurantId: String,
    restaurantName: String,
    lines: [{ itemId: String, name: String, unitPrice: Number, quantity: Number, lineTotal: Number, _id: false }],
    subtotal: Number,
    discount: Number,
    discountText: String,
    deliveryFee: Number,
    deliveryAddress: { label: String, text: String, lat: Number, lng: Number },
    etaMinutes: Number,
    total: Number,
    inputMode: String,
    status: { type: String, default: 'placed (simulated)' }
  },
  { timestamps: true }
);

const studyEventSchema = new mongoose.Schema(
  {
    participantId: String,
    condition: String,
    taskId: String,
    type: String,
    data: mongoose.Schema.Types.Mixed
  },
  { timestamps: true }
);

const Restaurant = mongoose.model('Restaurant', restaurantSchema);
const Order = mongoose.model('Order', orderSchema);
const StudyEvent = mongoose.model('StudyEvent', studyEventSchema);

async function createMongoStore(uri) {
  await mongoose.connect(uri, { serverSelectionTimeoutMS: 10000 });
  return {
    kind: 'mongodb',
    models: { Restaurant, Order, StudyEvent },
    async listRestaurants() {
      const list = await Restaurant.find().lean();
      return list.map(({ items, ...r }) => ({ ...r, itemCount: items.length }));
    },
    async listAllRestaurants() {
      return Restaurant.find().lean();
    },
    async getRestaurant(id) {
      return Restaurant.findById(id).lean();
    },
    async createOrder(order) {
      return (await Order.create(order)).toObject();
    },
    async listOrders(deviceId) {
      return Order.find(deviceId ? { deviceId } : {}).sort({ createdAt: -1 }).lean();
    },
    async deleteOrders(deviceId) {
      return (await Order.deleteMany({ deviceId })).deletedCount;
    },
    async addStudyEvent(event) {
      return (await StudyEvent.create(event)).toObject();
    },
    async listStudyEvents() {
      return StudyEvent.find().sort({ createdAt: 1 }).lean();
    },
    async deleteStudyEvents() {
      return (await StudyEvent.deleteMany({})).deletedCount;
    },
    async close() {
      await mongoose.disconnect();
    }
  };
}

module.exports = { createMongoStore, Restaurant };
