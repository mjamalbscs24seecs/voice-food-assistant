const { createMemoryStore } = require('./memoryStore');

async function createStore(uri = process.env.MONGODB_URI) {
  if (!uri) {
    console.log('[store] MONGODB_URI is empty: using the in-memory store (data resets on restart).');
    return createMemoryStore();
  }
  const { createMongoStore } = require('./mongoStore');
  const store = await createMongoStore(uri);
  console.log('[store] Connected to MongoDB.');
  if ((await store.listRestaurants()).length === 0) {
    console.log('[store] No restaurants found. Run "npm run seed" to load the mock menu.');
  }
  return store;
}

module.exports = { createStore };
