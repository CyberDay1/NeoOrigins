import assert from 'node:assert/strict';
import { strFromU8, strToU8, unzipSync, zipSync } from 'fflate';

import { editPower, lastValidPower, powerText } from '../../schema/powerJson.js';
import { serializePower } from '../../schema/originSerializer.js';
import { autosave } from '../../stores/autosave.js';
import { exportDatapack } from '../export.js';
import { exportMobDatapack } from '../mobExport.js';
import { importDatapack } from '../import.js';
import { importMobDatapack } from '../mobImport.js';

const start = { id: 'flight', type: 'origins:active_self', fields: {} };
const body = {
	type: 'addon:custom', id: 'internal', hidden: false, count: 0, empty: '', mode: null,
	extra: { empty: {}, list: [null, '', [], false] },
	condition: { type: 'origins:and', conditions: [{ type: 'apoli:fall_flying', inverted: true }] }
};
const edited = editPower(start, JSON.stringify(body));
assert.equal(edited.error, undefined);
const valid = edited.power;
assert.equal(valid.id, 'flight');
assert.deepEqual(JSON.parse(powerText(valid)), body);
assert.deepEqual(serializePower(valid, 'demo').json, body);
for (const raw of ['', '{', 'null', '0', '[]', '{}', '{"type":"  "}', '{"type":1}', '{"type":"a","n":1e999}']) {
	const result = editPower(valid, raw);
	assert.ok(result.error, raw);
	const reloaded = JSON.parse(JSON.stringify(result.power));
	assert.equal(powerText(reloaded), raw);
	assert.deepEqual(lastValidPower(reloaded), valid);
	assert.deepEqual(serializePower(reloaded, 'demo').json, body);
	assert.deepEqual(editPower(reloaded, JSON.stringify(body)).power, valid);
}
console.log('  pass  JSON editing, addon values, invalid drafts and recovery');

const encode = (value: unknown) => strToU8(JSON.stringify(value));
const grants = ['mod:outside', 'demo:flight', 'addon:external', 'demo:other', 'demo:current'];
const identity = {
	name: 'Example', powers: grants, extension: { enabled: false },
	target: { entity_type: 'minecraft:zombie' }
};
const files = {
	'pack.mcmeta': encode({ pack: { pack_format: 129, description: 'Test' } }),
	'data/demo/origins/power/flight.json': encode(body),
	'data/demo/powers/other.json': encode({ type: 'origins:active_self' }),
	'data/demo/origins/powers/current.json': encode({ type: 'neoorigins:active_dash' }),
	'data/demo/powers/current.json': encode({ type: 'addon:wrong_priority' }),
	'data/demo/origins/power/example.json': encode(identity),
	'data/demo/origins/mob_origins/example.json': encode(identity)
};
const zip = zipSync(files);
const player = importDatapack(zip);
const mob = importMobDatapack(zip);
assert.equal(player.draft.path, 'power/example');
assert.ok(!player.warnings.some((w) => w.includes('importing the first')));
for (const [result, path, build] of [
	[player, 'origins/power/example', () => exportDatapack(player.draft, 129)],
	[mob, 'mob_origins/example', () => exportMobDatapack(mob.draft, 129)]
] as const) {
	const { draft } = result;
	assert.equal(result.targetVersion, '26.4');
	assert.deepEqual(draft.externalPowers, ['mod:outside', 'addon:external']);
	assert.deepEqual(draft.powers.map((p) => p.type), ['addon:custom', 'origins:active_self', 'neoorigins:active_dash']);
	assert.deepEqual(draft.powers[0], valid);
	draft.powers[0] = editPower(valid, '{').power;
	await assert.rejects(build, /unfinished JSON/);
	draft.powers[0] = lastValidPower(draft.powers[0]);
	const out = unzipSync(new Uint8Array(await (await build()).arrayBuffer()));
	const origin = JSON.parse(strFromU8(out['data/demo/origins/' + path + '.json']));
	assert.deepEqual(origin.powers, grants);
	assert.deepEqual(origin.extension, identity.extension);
	assert.deepEqual(JSON.parse(strFromU8(out['data/demo/origins/powers/flight.json'])), body);
	assert.equal(Object.keys(out).filter((k) => k.includes('/powers/')).length, 3);
	console.log('  pass  ' + path + ' ZIP import, export guard, legacy paths and external grant order');
}

const writes: string[] = [];
Object.defineProperty(globalThis, 'localStorage', {
	configurable: true, value: { setItem: (_: string, value: string) => writes.push(value) }
});
const save = autosave<string>('test', 300);
save.schedule('previous');
save.schedule('latest');
save.flush();
save.flush();
save.schedule('deleted');
save.cancel();
save.flush();
assert.deepEqual(writes, ['"latest"']);
console.log('  pass  refresh flushes only the latest edit and clear cancels pending saves');
