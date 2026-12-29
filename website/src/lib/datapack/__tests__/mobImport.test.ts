// Round-trip test for `importMobDatapack` — the inverse of `exportMobDatapack`.
// Run with:
//
//   npm run check:mob
//
// (under the hood: `tsx src/lib/datapack/__tests__/mobImport.test.ts`).
//
// Framework-free — same shape as `check:import`. The core property under test
// is round-trip fidelity: a mob-origin draft exported and re-imported must
// reproduce the original draft (modulo the documented lossy spots), with no
// warnings for a clean editor-produced pack.

import { zipSync, unzipSync } from 'fflate';
import { selectedReasons, spawnReasonsFor } from '../spawnReasons.js';
import { packFormatFor } from '../versions.js';

import { exportMobDatapack } from '../mobExport.js';
import { ExportValidationError } from '../export.js';
import { importMobDatapack, MobImportError } from '../mobImport.js';
import type { MobOriginDraft } from '../../stores/mobOriginDraft.js';

let failed = 0;
let passed = 0;

function check(label: string, fn: () => void | Promise<void>): Promise<void> {
	return Promise.resolve()
		.then(fn)
		.then(() => {
			passed++;
			console.log(`  pass  ${label}`);
		})
		.catch((e: unknown) => {
			failed++;
			console.error(`  FAIL  ${label}`);
			console.error('         ' + (e instanceof Error ? e.message : String(e)));
		});
}

function assert(cond: unknown, msg: string): asserts cond {
	if (!cond) throw new Error(msg);
}

function deepEqual(a: unknown, b: unknown): boolean {
	if (a === b) return true;
	if (typeof a !== typeof b) return false;
	if (a === null || b === null) return a === b;
	if (Array.isArray(a) || Array.isArray(b)) {
		if (!Array.isArray(a) || !Array.isArray(b) || a.length !== b.length) return false;
		return a.every((x, i) => deepEqual(x, b[i]));
	}
	if (typeof a === 'object') {
		const ao = a as Record<string, unknown>;
		const bo = b as Record<string, unknown>;
		const ak = Object.keys(ao);
		const bk = Object.keys(bo);
		if (ak.length !== bk.length) return false;
		return ak.every((k) => k in bo && deepEqual(ao[k], bo[k]));
	}
	return false;
}

/** A minimal but valid draft: only the required identity + target. */
function minimalDraft(): MobOriginDraft {
	return {
		namespace: 'mypack',
		path: 'wraith',
		name: 'Wraith',
		description: '',
		icon: 'minecraft:zombie_spawn_egg',
		targetEntityType: 'minecraft:zombie',
		targetEntityTag: '',
		targetEntityTypes: [],
		powers: [],
		spawnRulesEnabled: false,
		weight: 0.25,
		timeOfDay: 'any',
		mutexGroup: '',
		replace: false,
		yRangeEnabled: false,
		yRangeMin: -64,
		yRangeMax: 320,
		lightRangeEnabled: false,
		lightRangeMin: 0,
		lightRangeMax: 15,
		spawnReasons: [],
		locationDimension: '',
		locationBiome: '',
		locationBiomeTag: '',
		locationBiomes: [],
		locationStructure: '',
		locationStructureTag: '',
		locationAllowWaterSurface: false,
		locationAllowOceanFloor: false,
		locationMinYEnabled: false,
		locationMinY: -64,
		locationMaxYEnabled: false,
		locationMaxY: 320,
		locationCanSeeSky: 'any',
		dropsEnabled: false,
		dropMode: 'additive',
		dropStrategy: 'independent_chance',
		dropPoolRolls: 1,
		dropEntries: []
	};
}

/**
 * A fully-loaded draft where every set value is non-default so the serializer
 * emits it and import restores it. Drops use the weighted strategy (so `weight`
 * is the meaningful field; `chance`/`rolls` stay at their defaults that the
 * serializer omits and import re-defaults to — keeping the round-trip exact).
 */
function fullDraft(): MobOriginDraft {
	const d = minimalDraft();
	d.path = 'spectre';
	d.name = 'Spectre';
	d.description = 'A spectral undead.';
	d.icon = 'minecraft:wither_skeleton_skull';
	d.powers = [
		{
			id: 'spectre_kit',
			type: 'neoorigins:starting_equipment',
			fields: {
				grant_id: 'mypack:spectre_kit',
				item: 'minecraft:iron_sword',
				count: 1
			}
		}
	];
	d.spawnRulesEnabled = true;
	d.weight = 0.5;
	d.timeOfDay = 'night';
	d.mutexGroup = 'undead';
	d.replace = true;
	d.yRangeEnabled = true;
	d.yRangeMin = 0;
	d.yRangeMax = 64;
	d.lightRangeEnabled = true;
	d.lightRangeMin = 0;
	d.lightRangeMax = 7;
	d.spawnReasons = ['natural', 'spawner'];
	d.locationDimension = 'minecraft:overworld';
	d.locationBiome = 'minecraft:plains';
	d.locationBiomeTag = 'minecraft:is_forest';
	d.locationBiomes = ['minecraft:swamp', 'minecraft:dark_forest'];
	d.locationStructure = 'minecraft:village_plains';
	d.locationStructureTag = 'minecraft:village';
	d.locationAllowWaterSurface = true;
	d.locationAllowOceanFloor = true;
	d.locationMinYEnabled = true;
	d.locationMinY = 10;
	d.locationMaxYEnabled = true;
	d.locationMaxY = 100;
	d.locationCanSeeSky = 'false';
	d.dropsEnabled = true;
	d.dropMode = 'replace';
	d.dropStrategy = 'weighted_pool';
	d.dropPoolRolls = 3;
	d.dropEntries = [{ item: 'minecraft:bone', countMin: 1, countMax: 3, chance: 1.0, rolls: 1, weight: 5 }];
	return d;
}

async function exportBytes(d: MobOriginDraft, packFormat?: number): Promise<Uint8Array> {
	const blob = await exportMobDatapack(d, packFormat);
	return new Uint8Array(await blob.arrayBuffer());
}

console.log('importMobDatapack');

await check('absent and explicit spawn/loot numbers survive all five targets', async () => {
	const text = new TextEncoder();
	const path = 'data/demo/origins/mob_origins/wolf.json';
	for (const version of ['1.21.1', '26.1', '26.2', '26.3', '26.4'] as const) {
		const format = packFormatFor(version);
		for (const value of [undefined, 0, 1]) {
			const input = {
				name: 'Wolf', target: { entity_type: 'minecraft:wolf' },
				spawn_rules: { time_of_day: 'night', weight: value },
				drops: { strategy: 'weighted_pool', pool_rolls: value, entries: [{ item: 'minecraft:diamond' }] }
			};
			const { draft } = importMobDatapack(zipSync({
				'pack.mcmeta': text.encode(JSON.stringify({ pack: { pack_format: format } })),
				[path]: text.encode(JSON.stringify(input))
			}));
			assert(draft.weight === (value ?? 0) && draft.dropPoolRolls === (value ?? 0), version);
			const read = async () => JSON.parse(new TextDecoder().decode(unzipSync(await exportBytes(draft, format))[path]));
			const result = await read();
			assert(result.spawn_rules.weight === value && result.drops.pool_rolls === value, version);
			draft.weight = 0.25;
			draft.dropPoolRolls = 2;
			const modified = await read();
			assert(modified.spawn_rules.weight === 0.25 && modified.drops.pool_rolls === 2, version);
		}
	}
});

await check('round-trips a minimal draft exactly, with no warnings', async () => {
	const original = minimalDraft();
	const res = importMobDatapack(await exportBytes(original));
	assert(res.warnings.length === 0, `unexpected warnings: ${res.warnings.join(' | ')}`);
	assert(
		deepEqual(res.draft, original),
		`draft mismatch.\n  expected: ${JSON.stringify(original)}\n  got:      ${JSON.stringify(res.draft)}`
	);
});

await check('round-trips a fully-loaded draft exactly, with no warnings', async () => {
	const original = fullDraft();
	const res = importMobDatapack(await exportBytes(original));
	assert(res.warnings.length === 0, `unexpected warnings: ${res.warnings.join(' | ')}`);
	assert(
		deepEqual(res.draft, original),
		`draft mismatch.\n  expected: ${JSON.stringify(original)}\n  got:      ${JSON.stringify(res.draft)}`
	);
});

await check('round-trips an entity-tag target', async () => {
	const original = minimalDraft();
	original.targetEntityType = '';
	original.targetEntityTag = 'minecraft:undead';
	const res = importMobDatapack(await exportBytes(original));
	assert(res.warnings.length === 0, `unexpected warnings: ${res.warnings.join(' | ')}`);
	assert(deepEqual(res.draft, original), `tag target mismatch: ${JSON.stringify(res.draft)}`);
});

await check('round-trips a multi-type (entity_types) target', async () => {
	const original = minimalDraft();
	original.targetEntityType = '';
	original.targetEntityTypes = ['minecraft:zombie', 'minecraft:husk'];
	const res = importMobDatapack(await exportBytes(original));
	assert(res.warnings.length === 0, `unexpected warnings: ${res.warnings.join(' | ')}`);
	assert(deepEqual(res.draft, original), `multi target mismatch: ${JSON.stringify(res.draft)}`);
});

await check('infers target version 1.21.1 from pack_format 48', async () => {
	const res = importMobDatapack(await exportBytes(minimalDraft(), 48));
	assert(res.targetVersion === '1.21.1', `got ${res.targetVersion}`);
});

for (const [version, format] of [['26.1', 101], ['26.2', 107], ['26.3', 121], ['26.4', 129]] as const) {
	await check(`round-trips MC ${version} with datapack format ${format}`, async () => {
		assert(packFormatFor(version) === format, 'wrong version selector format');
		const bytes = await exportBytes(minimalDraft(), format);
		const meta = JSON.parse(new TextDecoder().decode(unzipSync(bytes)['pack.mcmeta']));
		assert(meta.pack.pack_format === format, 'wrong datapack format');
		assert(meta.pack.min_format === format && meta.pack.max_format === format, 'missing modern format range');
		const result = importMobDatapack(bytes);
		assert(result.targetVersion === version, `got ${result.targetVersion}`);
		assert(result.warnings.length === 0, result.warnings.join('; '));
	});
}

await check('infers target version 26.1 from pack_format 84', async () => {
	const res = importMobDatapack(await exportBytes(minimalDraft(), 84));
	assert(res.targetVersion === '26.1', `got ${res.targetVersion}`);
});

await check('warns when component-form text actually loses data', async () => {
	// Hand-build a pack whose name uses a translate key (lossy → flattened).
	const enc = new TextEncoder();
	const zip = zipSync({
		'pack.mcmeta': enc.encode(JSON.stringify({ pack: { pack_format: 48 } })),
		'data/mypack/origins/mob_origins/wraith.json': enc.encode(
			JSON.stringify({
				name: { translate: 'mob.wraith.name', fallback: 'Wraith' },
				description: { text: '' },
				icon: 'minecraft:zombie_spawn_egg',
				target: { entity_type: 'minecraft:zombie' },
				powers: []
			})
		)
	});
	const res = importMobDatapack(zip);
	assert(res.draft.name === 'Wraith', `expected fallback flatten, got ${res.draft.name}`);
	assert(
		res.warnings.some((w) => w.toLowerCase().includes('flattened')),
		`expected a flatten warning, got: ${res.warnings.join(' | ')}`
	);
});

await check('throws MobImportError when no mob-origin file is present', () => {
	const enc = new TextEncoder();
	const zip = zipSync({
		'pack.mcmeta': enc.encode(JSON.stringify({ pack: { pack_format: 48 } }))
	});
	let threw = false;
	try {
		importMobDatapack(zip);
	} catch (e) {
		threw = e instanceof MobImportError;
	}
	assert(threw, 'expected MobImportError when mob-origin file is missing');
});

await check('throws MobImportError on non-zip bytes', () => {
	let threw = false;
	try {
		importMobDatapack(new Uint8Array([1, 2, 3, 4, 5]));
	} catch (e) {
		threw = e instanceof MobImportError;
	}
	assert(threw, 'expected MobImportError on garbage bytes');
});

await check('egg aliases follow the target across all five exports without changing the draft', async () => {
	const d = minimalDraft();
	d.spawnRulesEnabled = true;
	d.spawnReasons = ['spawn_egg', 'trial_spawner', 'spawn_item_use'];
	for (const version of ['1.21.1', '26.1', '26.2', '26.3', '26.4'] as const) {
		const reason = version === '1.21.1' ? 'spawn_egg' : 'spawn_item_use';
		const choices = spawnReasonsFor(version);
		assert(choices.includes(reason) && choices.includes('trial_spawner'), version);
		assert(choices.includes('load') === (version !== '1.21.1'), version);
		assert(choices.includes('dimension_travel') === (version !== '1.21.1'), version);
		const result = importMobDatapack(await exportBytes(d, packFormatFor(version)));
		assert(deepEqual(result.draft.spawnReasons, [reason, 'trial_spawner']), version);
		assert(deepEqual(result.draft.spawnReasons, selectedReasons(d.spawnReasons, version)), version);
	}
	assert(d.spawnReasons.length === 3, 'export mutated the draft');
});

await check('tag prefix and modern pack metadata survive a mob ZIP import', async () => {
	const d = minimalDraft();
	d.targetEntityType = '';
	d.targetEntityTag = '#minecraft:undead';
	const files = unzipSync(await exportBytes(d));
	files['pack.mcmeta'] = new TextEncoder().encode('{"pack":{"min_format":[129,0],"max_format":129}}');
	const result = importMobDatapack(zipSync(files));
	assert(result.targetVersion === '26.4', result.targetVersion);
	assert(result.draft.targetEntityTag === 'minecraft:undead', 'unexpected tag');
});

await check('export refuses ids the game cannot parse, and duplicate power ids', async () => {
	const bad: Array<(d: MobOriginDraft) => void> = [
		(d) => (d.targetEntityType = ''),
		(d) => (d.targetEntityTag = 'minecraft:undead'),
		(d) => (d.targetEntityType = 'minecraft:Bad Id'),
		(d) => { d.spawnRulesEnabled = true; d.spawnReasons = ['dimension_travel']; },
		(d) => (d.path = 'Wraith'),
		(d) => (d.path = ''),
		(d) => (d.namespace = 'My Pack'),
		(d) => (d.powers = [{ id: '', type: 'neoorigins:persistent_effect', fields: {} }]),
		(d) =>
			(d.powers = [
				{ id: 'a', type: 'neoorigins:persistent_effect', fields: {} },
				{ id: 'a', type: 'neoorigins:persistent_effect', fields: {} }
			])
	];
	for (const [i, mutate] of bad.entries()) {
		const d = minimalDraft();
		mutate(d);
		let threw = false;
		try {
			await exportMobDatapack(d);
		} catch (e) {
			threw = e instanceof ExportValidationError;
		}
		assert(threw, `case ${i} exported anyway`);
	}
});

console.log(`\n${passed} passed, ${failed} failed`);
if (failed > 0) {
	process.exit(1);
}
