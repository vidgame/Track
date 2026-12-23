import { test } from "node:test";
import assert from "node:assert/strict";
import { deletionLoss, isTypedName, needsNameToDelete } from "./deletion.ts";

test("the name is asked above 30 sets only", () => {
  assert.equal(needsNameToDelete(0), false);
  assert.equal(needsNameToDelete(30), false);
  assert.equal(needsNameToDelete(31), true);
});

test("the loss is counted, singular and plural", () => {
  assert.match(deletionLoss("Squat", 0), /aucune série/);
  assert.equal(deletionLoss("Squat", 1), "Squat : 1 série sera supprimée définitivement.");
  assert.equal(deletionLoss("Squat", 214), "Squat : 214 séries seront supprimées définitivement.");
});

test("typed name: case, accents, spaces and apostrophes do not matter, the rest does", () => {
  assert.ok(isTypedName(" developpe  COUCHE ", "Développé couché"));
  assert.ok(isTypedName("Tirage à l’élastique", "Tirage à l'élastique"));
  for (const typed of ["", " ", "Développé", "Développé couché 2"]) assert.equal(isTypedName(typed, "Développé couché"), false);
  // Names without Latin letters are compared too, not ignored.
  assert.equal(isTypedName("", "スクワット"), false);
  assert.ok(isTypedName("スクワット", "スクワット"));
});
