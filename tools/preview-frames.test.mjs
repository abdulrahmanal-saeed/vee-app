import { test } from "node:test";
import assert from "node:assert/strict";
import { compareFrames } from "./preview-frames.mjs";

const win = (name, total, late) =>
  "Window: " + name + "\r\nTotal frames rendered: " + total + "\r\nJanky frames: " + late + " (sample)\r\n";
const orb = win("VeeOrb", 780, 10);
const main = win("app.vee/app.vee.Main", 356, 76);

test("ignore app totals and compare windows separately", () => {
  const result = compareFrames("Total frames rendered: 1136\nJanky frames: 86\n" + orb + main);
  assert.equal(result.VeeOrb.percent, 1.28);
  assert.equal(result.Main.percent, 21.35);
  assert.equal(result.Main.changeInPercentagePointsVs038, 0);
});
test("no frames means no rate", () => {
  assert.equal(compareFrames(orb + win("app.vee/app.vee.Main", 0, 0)).Main.percent, null);
});
test("reject mixed samples and incomplete data", () => {
  for (const sample of [orb, main + orb + orb, main + win("VeeOrb", 1, 2)])
    assert.throws(() => compareFrames(sample));
});
