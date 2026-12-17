// In-memory store used when MONGODB_URI is empty. Same interface as mongoStore.
const crypto = require('crypto');
const seedMenu = require('../data/menu');

function createMemoryStore() {
  const restaurants = JSON.parse(JSON.stringify(seedMenu));
  let orders = [];
  let studyEvents = [];

  return {
    kind: 'memory',
    async listRestaurants() {
      return restaurants.map(({ items, ...r }) => ({ ...r, itemCount: items.length }));
    },
    async listAllRestaurants() {
      return JSON.parse(JSON.stringify(restaurants));
    },
    async getRestaurant(id) {
      const r = restaurants.find((x) => x._id === id);
      return r ? JSON.parse(JSON.stringify(r)) : null;
    },
    async createOrder(order) {
      const saved = { ...order, _id: crypto.randomUUID(), createdAt: new Date().toISOString() };
      orders.push(saved);
      return saved;
    },
    async listOrders(deviceId) {
      return orders.filter((o) => !deviceId || o.deviceId === deviceId).reverse();
    },
    async deleteOrders(deviceId) {
      const before = orders.length;
      orders = orders.filter((o) => o.deviceId !== deviceId);
      return before - orders.length;
    },
    async addStudyEvent(event) {
      const saved = { ...event, _id: crypto.randomUUID(), createdAt: new Date().toISOString() };
      studyEvents.push(saved);
      return saved;
    },
    async listStudyEvents() {
      return studyEvents.slice();
    },
    async deleteStudyEvents() {
      const n = studyEvents.length;
      studyEvents = [];
      return n;
    }
  };
}

module.exports = { createMemoryStore };
