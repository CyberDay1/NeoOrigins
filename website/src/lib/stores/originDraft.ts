import { validImportedLayers } from '../datapack/layers';
import { editorPersistence } from './editorPersistence';
import { TARGET_VERSIONS, DEFAULT_TARGET_VERSION, type TargetMcVersion } from '../datapack/versions';
import { writable } from 'svelte/store';

/**
 * In-memory draft model for the Origin editor.
 *
 * Mirrors the locked Identity-tab field set from
 * `planning/web_editor_scope.md` (2026-05-21). The on-disk JSON shape
 * (see `docs/schema/origin.schema.json`) is richer — `upgrades`,
 * `unchoosable`, `hidden`, translatable text objects — but the MVP
 * editor exposes only the five Identity fields plus a powers array.
 * The serializer pass (backlog task #14 / JSON Preview tab) will
 * lower this draft into the schema-conformant JSON.
 *
 * `impact` is stored lowercase to match the wire format directly —
 * the serializer emits it as-is (omitting the default `'none'`).
 */
export interface OriginDraft {
	/**
	 * Datapack namespace (the part before `:`). Defaults to `neoorigins`.
	 * Mirrors the in-game Java editor's split-field model: the path
	 * segment is stored separately from the namespace, and the two are
	 * joined with `:` at serialize time (see {@link fullId}).
	 *
	 * Java parallel: {@code OriginDraft.idPath} + {@code CUSTOM_NAMESPACE}
	 * in `src/main/java/com/cyberday1/neoorigins/screen/creator`. The
	 * Java editor pins the namespace to a constant; the web editor is
	 * intentionally more permissive (unknown user packs).
	 */
	namespace: string;
	/** Path segment of the id (everything after `:`), e.g. `wizard`. */
	path: string;
	/** Picker destination. New drafts use the built-in origin or class layer. */
	layerId: string;
	/** ZIP memberships with metadata, custom destinations or conditional entries. */
	importedLayers?: import('../datapack/layers').ImportedLayer[];
	name: string;
	description: string;
	/** Text glyph for MVP, e.g. "✦" or "@". No item picker yet. */
	icon: string;
	impact: 'none' | 'low' | 'medium' | 'high';
	order: number;
	/** Hidden from the in-game origin selection screen. */
	unchoosable: boolean;
	/** Excluded from listings entirely (developer/testing). */
	hidden: boolean;
	/** Empty for MVP; Powers tab (task #13) will populate. */
	powers: PowerDraft[];
	/**
	 * Optional progression entries — when the player meets the
	 * advancement, they're upgraded into the named origin (with optional
	 * chat announcement). Shared between origin- and class-layer
	 * authoring (`examples/class_tier_up/` is the canonical class case,
	 * but normal origins are allowed upgrades by the schema too).
	 *
	 * Kept `undefined` rather than `[]` until the user actually adds an
	 * entry, so the serializer can cleanly omit the field.
	 */
	upgrades?: Array<{ advancement: string; origin: string; announcement?: string }>;
	/**
	 * Top-level origin-JSON keys the editor has no UI for, carried verbatim
	 * from an imported datapack so export → hand-edit → import → export is
	 * lossless. `origin.schema.json` declares fifteen top-level properties;
	 * the Identity tab covers nine, leaving `tier_powers`, `spawn_location`,
	 * `required_mods`, `special`, `figura_model` and `figura_models`. Those
	 * used to be read and thrown away, so re-exporting a NeoOrigins origin
	 * quietly stripped its evolution tiers and spawn placement.
	 *
	 * Only ever populated by the importer (see `$lib/datapack/import.ts`);
	 * the serializer writes the entries back out with the mapped fields
	 * taking precedence. Keys the editor DOES own are never stored here, so
	 * an extras entry can never shadow an Identity-tab value.
	 *
	 * Left `undefined` when there is nothing to carry, so a draft authored
	 * from scratch serializes exactly as it did before.
	 */
	extras?: Record<string, unknown>;
	/** Tier-only files keyed by full id. These must never become base grants. */
	tierPowerFiles?: Record<string, { type: string; [key: string]: unknown }>;
	/**
	 * Fully-qualified power ids the origin grants that have no power file in the
	 * imported datapack — powers built into the mod (`neoorigins:*`) or supplied
	 * by another pack. The editor cannot show or edit them, but the serializer
	 * restores them in `origin.powers` so a round trip does not silently revoke
	 * grants, which loads fine and is therefore the hardest loss to notice.
	 *
	 * Only ever populated by the importer (see `$lib/datapack/import.ts`);
	 * `undefined` for a draft authored from scratch.
	 */
	externalPowers?: string[];
	externalPowerPositions?: number[];
}

export interface PowerDraft {
	/** Local id within the origin namespace. */
	id: string;
	/** Last qualified ID used by references. Editor metadata, never part of a power file. */
	referenceId?: string;
	/** Power type id, e.g. "neoorigins:starting_equipment". */
	type: string;
	/** Field values keyed by schema field name. */
	fields: Record<string, unknown>;
	/** Invalid text stays in the local draft. Exports wait for correction or restore. */
	unfinishedJson?: string;
	/** Explicit JSON fields containing values a form would treat as blank. */
	literalFields?: string[];
}

/**
 * Default namespace for new drafts — the in-game creator's `CUSTOM_NAMESPACE`.
 * `neoorigins` would let a new origin or power silently replace a shipped one.
 */
export const DEFAULT_NAMESPACE = 'neoorigins_custom';

/** Default layer id for new drafts — a normal origin in the vanilla picker. */
export const DEFAULT_LAYER_ID = 'neoorigins:origin';

/**
 * Built-in layer ids the UI surfaces in a `<select>`. Custom layers in
 * other namespaces are NOT blocked at the type level (the field is
 * `string`); they're just not in the dropdown for MVP.
 *
 * The `neoorigins:` namespace is deliberate — `origins:*` is reserved
 * for the Apoli compat layer and is NOT a valid choice for authored
 * NeoOrigins content.
 */
export const KNOWN_LAYERS = [
	{ id: 'neoorigins:origin', label: 'Origin' },
	{ id: 'neoorigins:class', label: 'Class' }
] as const;

/** Valid Minecraft namespace characters. */
export const NAMESPACE_PATTERN = /^[a-z0-9_.-]+$/;
/** Valid Minecraft resource-path characters (allows `/` for subfolders). */
export const PATH_PATTERN = /^[a-z0-9_/.-]+$/;
/**
 * Standard Minecraft ResourceLocation regex — `<namespace>:<path>`.
 * Used to validate `upgrades[].advancement` and `upgrades[].origin`.
 */
export const RESOURCE_LOCATION_PATTERN = /^[a-z0-9_.-]+:[a-z0-9_/.-]+$/;

export function createDraft(): OriginDraft {
	return {
		namespace: DEFAULT_NAMESPACE,
		path: '',
		layerId: DEFAULT_LAYER_ID,
		name: '',
		description: '',
		icon: '',
		impact: 'none',
		order: 0,
		unchoosable: false,
		hidden: false,
		powers: []
	};
}

/**
 * Derived helper: join `namespace` + `path` into a full resource id
 * (e.g. `neoorigins:wizard`). Not stored on the draft — recompute at
 * read time so the two halves never disagree.
 */
export function fullId(draft: Pick<OriginDraft, 'namespace' | 'path'>): string {
	return `${draft.namespace}:${draft.path}`;
}

// ── target Minecraft version / pack_format ───────────────────────────────
//
export { TARGET_VERSIONS, DEFAULT_TARGET_VERSION, packFormatFor, type TargetMcVersion, type TargetVersionOption } from '../datapack/versions';

export const targetVersion = writable<TargetMcVersion>(DEFAULT_TARGET_VERSION);

// ── persisted UI state (active tab) ──────────────────────────────────────
//
// Tab index is stored alongside the draft so a refresh lands the user back
// on whichever tab they were editing. Kept as a writable so `+page.svelte`
// can bind to it without an extra plumbing layer.

export type EditorTab = 'identity' | 'powers' | 'upgrades' | 'json';
export const KNOWN_TABS: readonly EditorTab[] = [
	'identity',
	'powers',
	'upgrades',
	'json'
] as const;

export const activeTab = writable<EditorTab>('identity');

// ── Powers tab view mode ─────────────────────────────────────────────────
//
// All three views edit the same draft. The selection is a session preference.
export type PowersView = 'form' | 'blocks' | 'json';
export const powersView = writable<PowersView>('form');

// ── draft store ──────────────────────────────────────────────────────────

export const draft = writable<OriginDraft>(createDraft());

export function resetDraft(): void {
	draft.set(createDraft());
	targetVersion.set(DEFAULT_TARGET_VERSION);
	activeTab.set('identity');
}

// Keep the existing key so earlier sessions remain recoverable.
export const STORAGE_KEY = 'neoorigins.editor.draft.v1';

function isEditorTab(v: unknown): v is EditorTab {
	return (
		v === 'identity' || v === 'powers' || v === 'upgrades' || v === 'json'
	);
}

function looksLikeDraft(d: unknown): d is OriginDraft {
	if (!d || typeof d !== 'object') return false;
	const o = d as Record<string, unknown>;
	return (
		typeof o.namespace === 'string' &&
		typeof o.path === 'string' &&
		typeof o.layerId === 'string' &&
		validImportedLayers(o.importedLayers) &&
		typeof o.name === 'string' &&
		typeof o.description === 'string' &&
		typeof o.icon === 'string' &&
		(o.impact === 'none' ||
			o.impact === 'low' ||
			o.impact === 'medium' ||
			o.impact === 'high') &&
		typeof o.order === 'number' &&
		typeof o.unchoosable === 'boolean' &&
		typeof o.hidden === 'boolean' &&
		Array.isArray(o.powers)
	);
}

export const { initPersistence, flushDraft, clearPersistedDraft, hasPrevious, replaceDraft, restorePrevious } =
	editorPersistence(STORAGE_KEY, createDraft, draft, targetVersion, activeTab, 'identity', looksLikeDraft, isEditorTab);
