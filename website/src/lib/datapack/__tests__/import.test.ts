import { validImportedLayers } from '../layers.js';
// Round-trip test for `importDatapack` — the inverse of `exportDatapack`.
// Run with:
//
//   npm run check:import
//
// (under the hood: `tsx src/lib/datapack/__tests__/import.test.ts`).
//
// Framework-free — same shape as `check:export`. The core property under
// test is round-trip fidelity: a draft exported and then re-imported must
// reproduce the original draft (modulo the documented lossy spots), with
// no warnings for a clean editor-produced pack.

import { zipSync, unzipSync } from 'fflate';
import { packFormatFor } from '../versions.js';

import { exportDatapack } from '../export.js';
import { importDatapack, ImportError } from '../import.js';
import type { OriginDraft } from '../../stores/originDraft.js';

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

/** Order-independent structural equality (objects compared by key set). */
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

function makeDraft(): OriginDraft {
	return {
		namespace: 'mypack',
		path: 'wizard',
		layerId: 'neoorigins:origin',
		name: 'Wizard',
		description: 'A spellcaster of arcane power.',
		icon: 'minecraft:enchanted_book',
		impact: 'medium',
		order: 5,
		unchoosable: false,
		hidden: false,
		powers: [
			{
				id: 'starter_robes',
				type: 'neoorigins:starting_equipment',
				fields: {
					grant_id: 'mypack:wizard_starter_robes',
					item: 'minecraft:leather_chestplate',
					count: 1
				}
			}
		]
	};
}

async function exportBytes(d: OriginDraft, packFormat?: number): Promise<Uint8Array> {
	const blob = await exportDatapack(d, packFormat);
	return new Uint8Array(await blob.arrayBuffer());
}

console.log('importDatapack');

await check('every singular origin, layer and power ZIP ordering keeps its IDs and class membership', async () => {
	const enc = new TextEncoder();
	const layer = ['data/demo/origins/layer/class.json', enc.encode('{"origins":["demo:swift"]}')] as const;
	const origin = ['data/demo/origins/origin/swift.json', enc.encode('{"powers":["demo:speed"]}')] as const;
	const speed = ['data/demo/origins/power/speed.json', enc.encode('{"type":"neoorigins:resource","max":4}')] as const;
	for (const entries of [[layer, origin, speed], [layer, speed, origin], [origin, layer, speed],
		[origin, speed, layer], [speed, origin, layer], [speed, layer, origin]]) {
		const result = importDatapack(zipSync(Object.fromEntries(entries)));
		for (const draft of [result.draft, importDatapack(await exportBytes(result.draft)).draft]) {
			assert(draft.path === 'swift' && draft.namespace === 'demo', draft.path);
			assert(draft.layerId === 'neoorigins:class', draft.layerId);
			assert(draft.powers.length === 1 && draft.powers[0].id === 'speed', 'lost speed');
			assert(draft.powers[0].fields.max === 4, 'lost speed body');
		}
	}
});

await check('real nested IDs survive singular-folder detection and native definitions take priority', async () => {
	const enc = new TextEncoder();
	for (const path of ['power/fox', 'layer/fox', 'origin/fox', 'forest/fox']) {
		const result = importDatapack(zipSync({
			['data/demo/origins/' + path + '.json']: enc.encode('{"powers":[]}'),
			'data/demo/origins/layer/class.json': enc.encode(JSON.stringify({ origins: ['demo:' + path] }))
		}));
		assert(result.draft.path === path && result.draft.layerId === 'neoorigins:class', path);
	}
	const native = importDatapack(zipSync({
		'data/demo/origins/origin/fox.json': enc.encode('{"name":"Alias","powers":[]}'),
		'data/demo/origins/origins/fox.json': enc.encode('{"name":"Native","powers":[]}')
	}));
	assert(native.draft.path === 'fox' && native.draft.name === 'Native', 'lost native definition');
});

await check('round-trips an origin-layer draft exactly, with no warnings', async () => {
	const original = makeDraft();
	const res = importDatapack(await exportBytes(original));
	assert(res.warnings.length === 0, `unexpected warnings: ${res.warnings.join(' | ')}`);
	assert(
		deepEqual(res.draft, original),
		`draft mismatch.\n  expected: ${JSON.stringify(original)}\n  got:      ${JSON.stringify(res.draft)}`
	);
});

// The form has no fields for a type with no schema branch, and says imported ones
// are kept; this is what makes that true.
await check('keeps every field of a power type the editor has no form for', async () => {
	const original = makeDraft();
	original.powers.push({
		id: 'arcane_speed',
		type: 'origins:conditioned_attribute',
		fields: {
			modifier: { attribute: 'minecraft:movement_speed', amount: 0.1, operation: 'addition' },
			condition: { type: 'origins:sneaking', inverted: true },
			tick_rate: 20
		}
	});
	const res = importDatapack(await exportBytes(original));
	assert(
		deepEqual(res.draft.powers, original.powers),
		`powers mismatch.\n  expected: ${JSON.stringify(original.powers)}\n  got:      ${JSON.stringify(res.draft.powers)}`
	);
});

await check('infers target version 1.21.1 from pack_format 48', async () => {
	const res = importDatapack(await exportBytes(makeDraft(), 48));
	assert(res.targetVersion === '1.21.1', `got ${res.targetVersion}`);
});

for (const [version, format] of [['26.1', 101], ['26.2', 107], ['26.3', 121], ['26.4', 129]] as const) {
	await check(`round-trips MC ${version} with datapack format ${format}`, async () => {
		assert(packFormatFor(version) === format, 'wrong version selector format');
		const bytes = await exportBytes(makeDraft(), format);
		const meta = JSON.parse(new TextDecoder().decode(unzipSync(bytes)['pack.mcmeta']));
		assert(meta.pack.pack_format === format, 'wrong datapack format');
		assert(meta.pack.min_format === format && meta.pack.max_format === format, 'missing modern format range');
		const result = importDatapack(bytes);
		assert(result.targetVersion === version, `got ${result.targetVersion}`);
		assert(result.warnings.length === 0, result.warnings.join('; '));
	});
}

await check('infers target version 26.1 from pack_format 84', async () => {
	const res = importDatapack(await exportBytes(makeDraft(), 84));
	assert(res.targetVersion === '26.1', `got ${res.targetVersion}`);
});

await check('standalone, foreign, short and additive layer files preserve their exact memberships', async () => {
	const enc = new TextEncoder();
	const origin = 'data/demo/origins/origins/a.json';
	const layer = {
		standalone: true, replace: true, name: { text: 'Jobs' }, order: 8, default_origin: 'demo:a',
		exclude_random: ['demo:a', 'demo:b'], extra: { keep: true },
		origins: ['demo:b', { origin: 'demo:a', condition: { type: 'demo:test' } },
			{ origins: ['demo:c', 'demo:a'], condition: { type: 'demo:other' } }]
	};
	const sources = {
		'data/demo/origins/origin_layers/class.json': layer,
		'data/other/origins/origin_layers/career.json': { origins: ['other:z', 'demo:a'] },
		'data/second/origin_layers/career.json': { origins: ['demo:a'], enabled: true },
		'data/base/origins/layer_additions/profession.json': { origins: ['demo:a'] }
	};
	for (const format of [48, 101, 107, 121, 129]) {
		const input = zipSync({
			'pack.mcmeta': enc.encode(JSON.stringify({ pack: { pack_format: format } })),
			[origin]: enc.encode(JSON.stringify({ name: 'A', description: 'Test', powers: [] })),
			...Object.fromEntries(Object.entries(sources).map(([k, body]) => [k, enc.encode(JSON.stringify(body))]))
		});
		const { draft, warnings } = importDatapack(input);
		assert(warnings.length === 0, warnings.join(' '));
		assert(draft.layerId === 'demo:class', draft.layerId);
		const output = unzipSync(await exportBytes(draft, format));
		for (const [path, original] of Object.entries(sources)) {
			assert(deepEqual(JSON.parse(new TextDecoder().decode(output[path])), original), path);
		}
		assert(!output['data/demo/origins/origin_layers/career.json'], 'rerouted a foreign picker');
		draft.path = 'new';
		const renamed = unzipSync(await exportBytes(draft, format));
		const edited = JSON.parse(new TextDecoder().decode(renamed[Object.keys(sources)[0]]));
		assert(edited.origins[0] === 'demo:b' && edited.origins[1].origin === 'demo:new', 'wrong rename');
		assert(edited.origins[2].origins.join(',') === 'demo:c,demo:new', 'batch lost membership');
		assert(edited.default_origin === 'demo:new' && edited.exclude_random[0] === 'demo:new', 'stale layer reference');
		assert(draft.importedLayers?.[0].body.default_origin === 'demo:a', 'mutated the input');
	}
});

await check('a foreign career picker keeps its namespace and rejects invalid layer paths', async () => {
	const files = unzipSync(await exportBytes(makeDraft()));
	const original = files['data/mypack/origins/origin_layers/origin.json'];
	delete files['data/mypack/origins/origin_layers/origin.json'];
	files['data/other/origins/origin_layers/career.json'] = original;
	const { draft } = importDatapack(zipSync(files));
	assert(draft.layerId === 'other:career', draft.layerId);
	assert(validImportedLayers(undefined), 'an earlier autosave without layers is supported');
	assert(validImportedLayers(draft.importedLayers), 'a preserved layer is valid');
	assert(!validImportedLayers([null]), 'malformed saved layer');
	assert(!validImportedLayers([{ ...draft.importedLayers![0], file: 3 }]), 'bad saved path');
	assert(!validImportedLayers([{ ...draft.importedLayers![0], body: {} }]), 'missing saved members');
	assert(!!unzipSync(await exportBytes(draft))['data/other/origins/origin_layers/career.json'], 'foreign layer missing');
	for (const file of ['data/../origins/origin_layers/x.json', 'data/x/origins/origin_layers/../x.json', 'pack.mcmeta']) {
		draft.importedLayers![0].file = file;
		let rejected = false;
		try { await exportBytes(draft); } catch { rejected = true; }
		assert(rejected, file);
	}
});

await check('round-trips a class-layer draft (layerId reconstructed)', async () => {
	const original = makeDraft();
	original.path = 'archmage';
	original.layerId = 'neoorigins:class';
	original.name = 'Archmage';
	const res = importDatapack(await exportBytes(original));
	assert(res.warnings.length === 0, `unexpected warnings: ${res.warnings.join(' | ')}`);
	assert(res.draft.layerId === 'neoorigins:class', `got layerId ${res.draft.layerId}`);
	assert(deepEqual(res.draft, original), `class draft mismatch: ${JSON.stringify(res.draft)}`);
});

await check('round-trips upgrades, omitting absent announcement', async () => {
	const original = makeDraft();
	original.upgrades = [
		{ advancement: 'mypack:wizard/tier_1', origin: 'mypack:archmage', announcement: 'Ascended!' },
		{ advancement: 'mypack:wizard/tier_2', origin: 'mypack:lich' }
	];
	const res = importDatapack(await exportBytes(original));
	assert(res.draft.upgrades?.length === 2, `expected 2 upgrades, got ${res.draft.upgrades?.length}`);
	assert(deepEqual(res.draft.upgrades, original.upgrades), `upgrades mismatch: ${JSON.stringify(res.draft.upgrades)}`);
});

await check('carries a power reference with no power file through to export', async () => {
	// Hand-build a pack whose origin references a power that isn't shipped —
	// the normal case for a mod built-in. Dropping it produced an origin that
	// still loaded but granted less, which is the hardest loss to spot.
	const enc = new TextEncoder();
	const zip = zipSync({
		'pack.mcmeta': enc.encode(JSON.stringify({ pack: { pack_format: 48 } })),
		'data/mypack/origins/origins/wizard.json': enc.encode(
			JSON.stringify({ powers: ['mypack:present', 'neoorigins:built_in'] })
		),
		'data/mypack/origins/powers/present.json': enc.encode(
			JSON.stringify({ type: 'neoorigins:flight' })
		),
		'data/mypack/origins/origin_layers/origin.json': enc.encode(
			JSON.stringify({ replace: false, origins: ['mypack:wizard'] })
		)
	});
	const res = importDatapack(zip);
	assert(res.draft.powers.length === 1, `expected 1 resolved power, got ${res.draft.powers.length}`);
	assert(res.draft.powers[0].id === 'present', `got ${res.draft.powers[0].id}`);
	assert(
		deepEqual(res.draft.externalPowers, ['neoorigins:built_in']),
		`expected the unresolved ref on externalPowers, got ${JSON.stringify(res.draft.externalPowers)}`
	);
	assert(
		res.warnings.some((w) => w.includes('neoorigins:built_in')),
		`expected a warning naming the carried power, got: ${res.warnings.join(' | ')}`
	);
	// The grant must survive the round trip back out to a datapack: exporting
	// and re-importing has to surface it again rather than lose it.
	const again = importDatapack(await exportBytes(res.draft));
	assert(
		deepEqual(again.draft.externalPowers, ['neoorigins:built_in']),
		`re-export dropped the external grant: ${JSON.stringify(again.draft.externalPowers)}`
	);
	assert(
		again.draft.powers.length === 1 && again.draft.powers[0].id === 'present',
		`the resolvable power did not survive the round trip`
	);
});

await check('imports the Origins/Apoli layout (no `origins/` prefix)', () => {
	// Upstream packs put origins at data/<ns>/origins/<id>.json, powers at
	// data/<ns>/powers/<id>.json and layers at data/<ns>/origin_layers/<id>.json.
	// The mod's COMPAT_CONVERTERs read this; the editor must too, or no
	// third-party pack can be opened at all.
	const enc = new TextEncoder();
	const zip = zipSync({
		'pack.mcmeta': enc.encode(JSON.stringify({ pack: { pack_format: 48 } })),
		'data/legacy/origins/wolf.json': enc.encode(
			JSON.stringify({ name: 'Wolf', icon: 'minecraft:bone', impact: 'medium', powers: ['legacy:howl'] })
		),
		'data/legacy/powers/howl.json': enc.encode(
			JSON.stringify({ type: 'origins:particle', particle: 'minecraft:note' })
		),
		'data/legacy/origin_layers/origin.json': enc.encode(
			JSON.stringify({ replace: false, origins: ['legacy:wolf'] })
		)
	});
	const res = importDatapack(zip);
	assert(res.draft.namespace === 'legacy', `got namespace ${res.draft.namespace}`);
	assert(res.draft.path === 'wolf', `got path ${res.draft.path}`);
	assert(res.draft.name === 'Wolf', `got name ${res.draft.name}`);
	assert(res.draft.powers.length === 1, `expected the compat-path power to load, got ${res.draft.powers.length}`);
	assert(res.draft.powers[0].type === 'origins:particle', `got type ${res.draft.powers[0].type}`);
	assert(res.draft.layerId === 'neoorigins:origin', `got layer ${res.draft.layerId}`);
	assert(
		res.draft.externalPowers === undefined,
		`compat-path power should have resolved, not been carried: ${JSON.stringify(res.draft.externalPowers)}`
	);
});

await check('does not mistake a powers/ file for a compat-layout origin', () => {
	// `data/<ns>/origins/powers/x.json` matches the compat origin shape unless
	// the sibling directories are excluded — it would import as an origin
	// whose id is `powers/x`.
	const enc = new TextEncoder();
	const zip = zipSync({
		'pack.mcmeta': enc.encode(JSON.stringify({ pack: { pack_format: 48 } })),
		'data/mypack/origins/origins/wizard.json': enc.encode(
			JSON.stringify({ powers: ['mypack:present'] })
		),
		'data/mypack/origins/powers/present.json': enc.encode(
			JSON.stringify({ type: 'neoorigins:flight' })
		),
		'data/mypack/origins/origin_layers/origin.json': enc.encode(
			JSON.stringify({ replace: false, origins: ['mypack:wizard'] })
		)
	});
	const res = importDatapack(zip);
	assert(res.draft.path === 'wizard', `imported the wrong file as the origin: ${res.draft.path}`);
	assert(
		!res.warnings.some((w) => w.includes('defines 2 origins')),
		`powers/ and origin_layers/ leaked into origin discovery: ${res.warnings.join(' | ')}`
	);
});

await check('carries editor-less origin fields through a round trip', async () => {
	// The six top-level keys origin.schema.json declares but the Identity tab
	// has no widget for. These used to be read past and dropped with an empty
	// warning list, so re-exporting a shipped NeoOrigins origin stripped its
	// evolution tiers and its spawn placement.
	const enc = new TextEncoder();
	const zip = zipSync({
		'pack.mcmeta': enc.encode(JSON.stringify({ pack: { pack_format: 48 } })),
		'data/mypack/origins/origins/wizard.json': enc.encode(
			JSON.stringify({
				name: 'Wizard',
				powers: ['mypack:present'],
				special: true,
				required_mods: ['irons_spellbooks'],
				spawn_location: { dimension: 'minecraft:the_end' },
				figura_model: 'wizard_base',
				figura_models: { tiers: { '1': 'wizard_tier1' } },
				tier_powers: [{ tier: 1, add: ['mypack:present'], remove: [] }]
			})
		),
		'data/mypack/origins/powers/present.json': enc.encode(
			JSON.stringify({ type: 'neoorigins:flight' })
		),
		'data/mypack/origins/origin_layers/origin.json': enc.encode(
			JSON.stringify({ replace: false, origins: ['mypack:wizard'] })
		)
	});
	const res = importDatapack(zip);
	const keys = Object.keys(res.draft.extras ?? {}).sort();
	assert(
		deepEqual(keys, [
			'figura_model',
			'figura_models',
			'required_mods',
			'spawn_location',
			'special',
			'tier_powers'
		]),
		`unexpected extras keys: ${keys.join(', ')}`
	);
	assert(
		res.warnings.some((w) => w.includes('spawn_location')),
		`expected a carried-fields warning, got: ${res.warnings.join(' | ')}`
	);
	// Export again and confirm the six keys survive byte-for-byte.
	const round = importDatapack(await exportBytes(res.draft));
	assert(
		deepEqual(round.draft.extras, res.draft.extras),
		`extras did not survive re-export: ${JSON.stringify(round.draft.extras)}`
	);
});

await check('preserves tier-only files without granting them at tier zero or overwriting them', async () => {
	const enc = new TextEncoder();
	const zip = zipSync({
		'pack.mcmeta': enc.encode(JSON.stringify({ pack: { min_format: [121, 0], max_format: 121 } })),
		'data/mypack/origins/origins/wizard.json': enc.encode(
			JSON.stringify({
				name: 'Wizard',
				powers: [],
				tier_powers: [{ tier: 1, add: ['mypack:archmagery'], remove: [] }]
			})
		),
		'data/mypack/powers/archmagery.json': enc.encode(
			JSON.stringify({ type: 'addon:flight', options: {}, flag: false })
		),
		'data/mypack/origins/origin_layers/origin.json': enc.encode(
			JSON.stringify({ replace: false, origins: ['mypack:wizard'] })
		)
	});
	const res = importDatapack(zip);
	assert(res.draft.powers.length === 0, `expected no base powers, got ${res.draft.powers.length}`);
	assert(
		res.warnings.some((w) => w.includes('mypack:archmagery')),
		`expected a tier_powers warning, got: ${res.warnings.join(' | ')}`
	);
	assert(res.targetVersion === '26.3', 'modern target was lost');
	const files = unzipSync(await exportBytes(res.draft));
	const read = (path: string) => JSON.parse(new TextDecoder().decode(files[path]));
	const origin = read('data/mypack/origins/origins/wizard.json');
	assert(origin.powers.length === 0 && origin.tier_powers[0].add[0] === 'mypack:archmagery', 'base grants changed');
	const power = read('data/mypack/origins/powers/archmagery.json');
	assert(power.type === 'addon:flight' && power.flag === false && Object.keys(power.options).length === 0, 'lost addon data');
	res.draft.powers.push({ id: 'archmagery', type: 'neoorigins:resource', fields: {} });
	let refused = false;
	try { await exportBytes(res.draft); } catch (e) { refused = String(e).includes('archmagery'); }
	assert(refused, 'overwrote a tier file');
});

await check('reads single-key { text } components losslessly, with no warning', () => {
	// The shape NeoOrigins' own shipped origins use (asura, golden_body,
	// iron_monk, qi_cultivator, sword_immortal, windwalker). Before `text`
	// was handled this silently produced an empty name AND description
	// with an empty `warnings` array — the pack looked like it imported fine.
	const enc = new TextEncoder();
	const zip = zipSync({
		'pack.mcmeta': enc.encode(JSON.stringify({ pack: { pack_format: 48 } })),
		'data/neoorigins/origins/origins/asura.json': enc.encode(
			JSON.stringify({
				name: { text: 'Asura' },
				description: { text: 'A wrathful demigod of the battlefield.' },
				icon: 'minecraft:netherite_sword',
				impact: 'high',
				powers: []
			})
		),
		'data/neoorigins/origins/origin_layers/origin.json': enc.encode(
			JSON.stringify({ replace: false, origins: ['neoorigins:asura'] })
		)
	});
	const res = importDatapack(zip);
	assert(res.draft.name === 'Asura', `expected "Asura", got ${JSON.stringify(res.draft.name)}`);
	assert(
		res.draft.description === 'A wrathful demigod of the battlefield.',
		`expected the description text, got ${JSON.stringify(res.draft.description)}`
	);
	assert(res.warnings.length === 0, `unexpected warnings: ${res.warnings.join(' | ')}`);
});

await check('warns when component-form text actually loses data', () => {
	const enc = new TextEncoder();
	const zip = zipSync({
		'pack.mcmeta': enc.encode(JSON.stringify({ pack: { pack_format: 48 } })),
		'data/mypack/origins/origins/wizard.json': enc.encode(
			JSON.stringify({
				name: { translate: 'origin.mypack.wizard.name', fallback: 'Wizard' },
				description: { text: 'Styled', color: 'blue' },
				powers: []
			})
		),
		'data/mypack/origins/origin_layers/origin.json': enc.encode(
			JSON.stringify({ replace: false, origins: ['mypack:wizard'] })
		)
	});
	const res = importDatapack(zip);
	assert(res.draft.name === 'Wizard', `expected fallback flatten, got ${res.draft.name}`);
	assert(res.draft.description === 'Styled', `expected "Styled", got ${res.draft.description}`);
	assert(
		res.warnings.some((w) => w.toLowerCase().includes('flattened')),
		`expected a flatten warning, got: ${res.warnings.join(' | ')}`
	);
});

await check('throws ImportError when no origin file is present', () => {
	const enc = new TextEncoder();
	const zip = zipSync({
		'pack.mcmeta': enc.encode(JSON.stringify({ pack: { pack_format: 48 } }))
	});
	let threw = false;
	try {
		importDatapack(zip);
	} catch (e) {
		threw = e instanceof ImportError;
	}
	assert(threw, 'expected ImportError when origin file is missing');
});

await check('throws ImportError on non-zip bytes', () => {
	let threw = false;
	try {
		importDatapack(new Uint8Array([1, 2, 3, 4, 5]));
	} catch (e) {
		threw = e instanceof ImportError;
	}
	assert(threw, 'expected ImportError on garbage bytes');
});

console.log(`\n${passed} passed, ${failed} failed`);
if (failed > 0) {
	process.exit(1);
}
