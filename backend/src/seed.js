// Loads the mock menu into MongoDB (replaces existing restaurants).
require('dotenv').config();
const mongoose = require('mongoose');
const menu = require('./data/menu');

(async () => {
  if (!process.env.MONGODB_URI) {
    console.error('Set MONGODB_URI in .env first (the in-memory store needs no seeding).');
    process.exit(1);
  }
  const { createMongoStore } = require('./store/mongoStore');
  const store = await createMongoStore(process.env.MONGODB_URI);
  const { Restaurant } = store.models;
  await Restaurant.deleteMany({});
  await Restaurant.insertMany(menu);
  console.log(`Seeded ${menu.length} restaurants.`);
  await mongoose.disconnect();
})().catch((err) => {
  console.error('Seeding failed:', err.message);
  process.exit(1);
});
