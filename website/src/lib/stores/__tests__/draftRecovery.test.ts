import assert from 'node:assert/strict';
import { get, writable } from 'svelte/store';
import { strToU8, zipSync } from 'fflate';
import { importDatapack } from '../../datapack/import.js';
import { importMobDatapack } from '../../datapack/mobImport.js';
import { loadTemplate } from '../../datapack/templateDraft.js';
import type { TargetMcVersion } from '../../datapack/versions.js';
import { editorPersistence } from '../editorPersistence.js';
import { createDraft, STORAGE_KEY as ORIGIN, type PowerDraft } from '../originDraft.js';
import { createMobDraft, STORAGE_KEY as MOB } from '../mobOriginDraft.js';

const storage = new Map<string, string>();
let full = false;
let consent = false;
let prompts = 0;
Object.defineProperty(globalThis, 'localStorage', { value: {
	getItem: (key: string) => storage.get(key) ?? null,
	setItem(key: string, value: string) {
		if (full) throw new Error('Storage full');
		storage.set(key, value);
	},
	removeItem: (key: string) => storage.delete(key)
} });

function open<D extends { name: string; powers: PowerDraft[] }>(key: string, fresh: () => D) {
	const page = Object.assign(new EventTarget(), { confirm() { prompts++; return consent; } });
	Object.defineProperty(globalThis, 'window', { value: page, configurable: true });
	const draft = writable(fresh());
	const version = writable<TargetMcVersion>('1.21.1');
	const tab = writable<string>('identity');
	const persistence = editorPersistence(key, fresh, draft, version, tab, 'identity',
		(v): v is D => !!v && typeof v === 'object' && 'powers' in v,
		(v): v is string => typeof v === 'string');
	persistence.initPersistence();
	return { ...persistence, draft, tab, version, page };
}

const meta = strToU8('{"pack":{"pack_format":48}}');
const origin = importDatapack(zipSync({
	'pack.mcmeta': meta,
	'data/new/origins/origins/owl.json': strToU8('{"name":"Owl","description":"Sky","powers":[]}'),
	'data/new/origins/origin_layers/origin.json': strToU8('{"origins":["new:owl"]}')
}));
const mob = importMobDatapack(zipSync({
	'pack.mcmeta': meta,
	'data/new/origins/mob_origins/wolf.json': strToU8('{"name":"Wolf","target":{"entity_type":"minecraft:wolf"},"powers":[]}')
}));
const template = loadTemplate({
	id: 'example:otter', localId: 'otter', layerPath: 'origin', name: 'Otter', tierPowerCount: 0,
	isClass: false, icon: null, impact: 'none', originBody: { name: 'Otter', powers: [] }, powers: {}
}, { namespace: 'example', generatedFrom: 'test', packFormat: 48, entries: [] });

function exercise<D extends { name: string; powers: PowerDraft[] }>(
	key: string, fresh: () => D, result: { draft: D; targetVersion: TargetMcVersion; warnings: string[] }
) {
	storage.delete(key);
	const edit = open(key, fresh);
	const partial = { id: 'flight', type: 'neoorigins:flight', fields: {}, unfinishedJson: '{"type":' };
	edit.draft.set({ ...fresh(), name: 'In progress', powers: [partial] });
	edit.tab.set('powers');
	edit.version.set('26.3');
	consent = false;
	const asked = prompts;
	assert.throws(() => key === MOB ? importMobDatapack(new Uint8Array()) : importDatapack(new Uint8Array()));
	assert.equal(prompts, asked);
	assert.equal(edit.replaceDraft(result), false);
	assert.equal(prompts, asked + 1);
	assert.equal(get(edit.draft).name, 'In progress');
	assert.equal(get(edit.hasPrevious), false);

	consent = true;
	full = true;
	assert.throws(() => edit.replaceDraft(result), /unchanged/);
	assert.equal(get(edit.draft).name, 'In progress');
	full = false;
	assert.equal(edit.replaceDraft(result), true);
	assert.equal(get(edit.draft).name, result.draft.name);
	assert.equal(get(edit.hasPrevious), true);
	edit.page.dispatchEvent(new Event('pagehide'));

	const reopened = open(key, fresh);
	assert.equal(get(reopened.hasPrevious), true);
	assert.equal(get(reopened.draft).name, result.draft.name);
	consent = false;
	assert.equal(reopened.restorePrevious(), false);
	consent = true;
	assert.equal(reopened.restorePrevious(), true);
	assert.equal(get(reopened.draft).powers[0].unfinishedJson, partial.unfinishedJson);
	assert.equal(get(reopened.version), '26.3');
	assert.equal(get(reopened.tab), 'powers');
	reopened.draft.update((d) => ({ ...d, name: 'Last keystroke' }));
	reopened.page.dispatchEvent(new Event('pagehide'));
	const afterNavigation = open(key, fresh);
	assert.equal(get(afterNavigation.draft).name, 'Last keystroke');
	assert.equal(afterNavigation.restorePrevious(), true);
	assert.equal(get(afterNavigation.draft).name, result.draft.name);
}

exercise(ORIGIN, createDraft, origin);
exercise(ORIGIN, createDraft, template);
exercise(MOB, createMobDraft, mob);
assert.equal(JSON.parse(storage.get(ORIGIN)!).draft.name, 'Otter');
assert.equal(JSON.parse(storage.get(MOB)!).draft.name, 'Wolf');
console.log('  pass  ZIP and template recovery, cancel, quota, reload, navigation, invalid JSON and independent editors');

storage.set(ORIGIN, '{invalid');
const corrupt = open(ORIGIN, createDraft);
corrupt.page.dispatchEvent(new Event('pagehide'));
assert.equal(storage.get(ORIGIN), '{invalid', 'a blank editor cannot overwrite an unreadable save on load');

storage.delete(ORIGIN);
const blank = open(ORIGIN, createDraft);
full = true;
consent = false;
assert.equal(blank.replaceDraft(origin), false);
assert.equal(get(blank.draft).name, createDraft().name);
consent = true;
assert.equal(blank.replaceDraft(origin), true);
assert.equal(get(blank.draft).name, 'Owl');
assert.equal(storage.has(ORIGIN), false);
assert.throws(() => blank.replaceDraft(template), /unchanged/);
assert.equal(get(blank.draft).name, 'Owl');
full = false;
console.log('  pass  unreadable saves and explicit in-memory import on a blank editor');
