"use strict";
var assert = require("assert");
var prefs = require("../assets/www/action-prefs.js");
assert.strictEqual(prefs.definitions.length, 19);
var ids = new Set();
prefs.definitions.forEach(function (d) {
  assert(!ids.has(d[0]), "Unique preference");
  ids.add(d[0]);
  assert(prefs.valid(d[0], d[2]), "Valid default " + d[0]);
  assert(!prefs.valid(d[0], "not-a-value"), "Reject invalid value");
});
assert(!prefs.valid("lab_target", 101));
assert(!prefs.valid("lab_floor", 0));
assert(!prefs.valid("unknown", "on"));
assert(prefs.set("lab_target", 90));
assert.strictEqual(prefs.get("lab_target"), "90");
assert(!prefs.set("lab_target", 101));
assert.strictEqual(prefs.get("lab_target"), "90");
console.log("Action preference tests passed");
