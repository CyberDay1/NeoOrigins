// Every "Load vanilla template" entry exports back the origin it came from:
// same keys (tier_powers included), same power list, same power bodies.
//
//   npx tsx src/lib/datapack/__tests__/templates.test.ts

import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

import { loadTemplate } from '../templateDraft.js';
import type { TemplateEntry, TemplateManifest } from '../vanillaTemplates.js';
import { renamePower, resolvePowerReferences } from '../../schema/powerReferences.js';
import { serializeOrigin } from '../../schema/originSerializer.js';

let failed = 0;
let passed = 0;
function check(label: string, fn: () => void): void {
	try {
		fn();
		passed++;
		console.log(`  pass  ${label}`);
	} catch (e) {
		failed++;
		console.error(`  FAIL  ${label}`);
		console.error('         ' + (e instanceof Error ? e.message : String(e)));
	}
}
function assert(cond: unknown, msg: string): asserts cond {
	if (!cond) throw new Error(msg);
}
const canon = (v: unknown): string =>
	JSON.stringify(v, (_k, x) =>
		x && typeof x === 'object' && !Array.isArray(x)
			? Object.fromEntries(Object.keys(x).sort().map((k) => [k, (x as Record<string, unknown>)[k]]))
			: x
	);

const manifest = JSON.parse(
	readFileSync(fileURLToPath(new URL('../../../../static/vanilla-templates.json', import.meta.url)), 'utf8')
) as TemplateManifest & { entries: TemplateEntry[] };

check('every template exports its own origin body, tier_powers included', () => {
	assert(manifest.entries.length >= 70, `only ${manifest.entries.length} templates`);
	const bad: string[] = [];
	let tiers = 0;
	for (const entry of manifest.entries) {
		const bundle = serializeOrigin(loadTemplate(entry, manifest).draft);
		if ('tier_powers' in bundle.origin) tiers++;
		// impact "none" is the default and is written by omission
		const want = { ...entry.originBody };
		if (want.impact === 'none') delete want.impact;
		if (canon(bundle.origin) !== canon(want)) {
			bad.push(`${entry.id}\n      was ${canon(entry.originBody)}\n      now ${canon(bundle.origin)}`);
		}
	}
	assert(tiers >= 50, `tier_powers exported on only ${tiers}`);
	assert(bad.length === 0, `${bad.length} changed:\n${bad.slice(0, 5).join('\n')}`);
});

check('bundled tier powers use the mod provider without missing-file warnings', () => {
	for (const entry of manifest.entries) {
		if (!entry.tierPowerCount) continue;
		const { warnings, draft } = loadTemplate(entry, manifest);
		assert(!warnings.some((w) => w.includes('no usable file')), entry.id + ' reports missing bundled powers');
		assert(!Object.keys(draft.tierPowerFiles ?? {}).length, entry.id + ' copied bundled tier files');
		assert(warnings.some((w) => w.includes('tier_powers')), entry.id + ' lost its evolution note');
	}
});

check('every template exports its power bodies unchanged', () => {
	const bad: string[] = [];
	for (const entry of manifest.entries) {
		const bundle = serializeOrigin(loadTemplate(entry, manifest).draft);
		for (const p of bundle.powers) {
			const src = entry.powers[p.id];
			if (src === undefined) continue;
			if (canon(JSON.parse(src)) !== canon(p.json)) bad.push(`${p.fullId}\n      was ${src}\n      now ${canon(p.json)}`);
		}
	}
	assert(bad.length === 0, `${bad.length} changed:\n${bad.slice(0, 5).join('\n')}`);
});

check('Wraith phase renames follow tier removals in previews, saved drafts and exports', () => {
	const entry = manifest.entries.find((e) => e.id === 'neoorigins:wraith')!;
	const draft = loadTemplate(entry, manifest).draft;
	const index = draft.powers.findIndex((p) => p.id === 'wraith_phase');
	assert(index >= 0, 'missing Wraith phase');
	const direct = structuredClone(draft);
	direct.powers[index].id = 'wraith_phase_2';
	const editing = renamePower(draft, index, '');
	const renamed = renamePower(structuredClone(editing), index, 'wraith_phase_2');
	for (const copy of [direct, renamed]) {
		const { origin, powers } = serializeOrigin(copy);
		assert(powers.some((p) => p.fullId === 'neoorigins:wraith_phase_2'), 'missing renamed file');
		const tiers = origin.tier_powers as { remove: string[] }[];
		assert(tiers[0].remove[0] === 'neoorigins:wraith_phase_2', 'stale tier removal');
	}
	assert(draft.powers[index].id === 'wraith_phase', 'mutated original');
});

check('two edits can swap names without rewriting either reference twice', () => {
	const draft = {
		namespace: 'demo',
		powers: [
			{ id: 'red', type: 'demo:example', fields: { resource: 'demo:blue' } },
			{ id: 'blue', type: 'demo:example', fields: { resource: 'demo:red' } }
		],
		extras: { tier_powers: [{ add: ['demo:red'], remove: ['demo:blue'] }] }
	};
	const conflict = renamePower(draft, 0, 'blue');
	assert(conflict.extras.tier_powers[0].add[0] === 'demo:red', 'conflicting move took effect');
	const swapped = renamePower(conflict, 1, 'red');
	const tier = swapped.extras.tier_powers[0];
	assert(tier.add[0] === 'demo:blue' && tier.remove[0] === 'demo:red', 'swapped tier');
	assert(swapped.powers[0].fields.resource === 'demo:red', 'first reference');
	assert(swapped.powers[1].fields.resource === 'demo:blue', 'second reference');
	const chain = renamePower(conflict, 1, 'green');
	assert(chain.powers[0].fields.resource === 'demo:green', 'destination was freed');
	assert(chain.powers[1].fields.resource === 'demo:blue', 'chained rename ran twice');
});

check('renames update only exact power and resource references, including tier-only files', () => {
	const draft = {
		namespace: 'demo',
		powers: [
			{ id: 'mana', type: 'neoorigins:resource', fields: {} },
			{ id: 'use', type: 'demo:mana', fields: {
				resource_cost: 'demo:mana', item: 'demo:mana', grant_id: 'demo:mana',
				action: { resource: 'demo:mana', power_id: 'other:mana' }
			} }
		],
		extras: { tier_powers: [{ add: ['demo:mana', 'other:mana'], remove: ['demo:mana'] }] },
		tierPowerFiles: { 'demo:advanced': { type: 'demo:mana', power: 'demo:mana' } }
	};
	const conflict = renamePower(draft, 0, 'use');
	assert(conflict.powers[1].fields.resource_cost === 'demo:mana', 'ambiguous intermediate rename');
	const updated = renamePower(conflict, 0, 'energy');
	const { fields, type } = updated.powers[1];
	assert(type === 'demo:mana' && fields.item === 'demo:mana' && fields.grant_id === 'demo:mana', 'non-power field');
	assert(fields.resource_cost === 'demo:energy' && fields.action?.resource === 'demo:energy', 'resource');
	assert(fields.action?.power_id === 'other:mana', 'other namespace');
	assert(updated.tierPowerFiles['demo:advanced'].power === 'demo:energy', 'tier file');
	const tier = updated.extras.tier_powers[0];
	assert(tier.add.join(',') === 'demo:energy,other:mana' && tier.remove[0] === 'demo:energy', 'tier');
});

check('a rename waits for unfinished JSON in another power without discarding the edit', () => {
	const draft = {
		namespace: 'demo',
		powers: [
			{ id: 'mana', type: 'neoorigins:resource', fields: {} },
			{ id: 'use', type: 'neoorigins:active_ability', fields: { resource_cost: 'demo:mana' },
				unfinishedJson: '{"resource_cost":"demo:mana"' }
		]
	};
	const pending = renamePower(draft, 0, 'charge');
	assert(pending.powers[1].unfinishedJson === draft.powers[1].unfinishedJson, 'lost the unfinished edit');
	assert(pending.powers[1].fields.resource_cost === 'demo:mana', 'updated too early');
	delete pending.powers[1].unfinishedJson;
	const resolved = resolvePowerReferences(pending);
	assert(resolved.powers[1].fields.resource_cost === 'demo:charge', 'stale reference after repair');
});

check('new drafts default to the creator namespace, never neoorigins', () => {
	// originDraft.ts / mobOriginDraft.ts import SvelteKit modules node cannot load, so read the source
	const read = (rel: string) => readFileSync(fileURLToPath(new URL(rel, import.meta.url)), 'utf8');
	for (const rel of ['../../stores/originDraft.ts', '../../stores/mobOriginDraft.ts']) {
		assert(/DEFAULT_NAMESPACE = 'neoorigins_custom'/.test(read(rel)), `${rel} default namespace`);
	}
	for (const rel of ['../import.ts', '../mobImport.ts']) {
		assert(!/namespace: 'neoorigins',/.test(read(rel)), `${rel} blank draft still uses neoorigins`);
	}
});

console.log(`\n${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
