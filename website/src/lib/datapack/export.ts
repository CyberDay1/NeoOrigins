// Datapack `.zip` export.
//
// Lowers the in-memory `OriginDraft` to disk via `serializeOrigin`
// (see `src/lib/schema/originSerializer.ts`) and packs the resulting
// JSON files into a zip with `fflate`. Layout, locked in
// `planning/web_editor_scope.md` §3:
//
//   pack.mcmeta
//   data/<ns>/origins/origins/<localId>.json
//   data/<ns>/origins/origin_layers/<layerPath>.json   (layer-extension)
//   data/<ns>/origins/powers/<powerLocalId>.json       (one per power)
//
// New drafts add an entry to their picker. Imported drafts can have several
// layer documents, each written back to its original path and namespace.
//
// `fflate.zipSync` is fine here — the payloads are a handful of small
// JSON files (KB-range), so the sync cost is negligible and we dodge
// async-callback shape juggling.

import { zipSync, type Zippable } from 'fflate';

import { serializeOrigin } from '$lib/schema/originSerializer';
import type { OriginDraft } from '$lib/stores/originDraft';
import { namespaceError, pathError, resourceIdError } from './ids';
import { validLayerFile } from './layers';

/** Default datapack format for MC 1.21.1; the UI passes the selected version's format. */
const DEFAULT_PACK_FORMAT = 48;

/**
 * Default filename used when the draft has no namespaced id yet.
 * Matches the prose style of the mod's own `pack.mcmeta` description.
 */
const FALLBACK_FILENAME = 'neoorigins_custom_datapack.zip';

// ── export validation gate ──────────────────────────────────────────────────
//
// A blank origin path or blank power id would export broken files like
// `data/<ns>/origins/origins/.json`, and duplicate power ids would collide
// on the same `powers/<id>.json` entry (last write wins, silently). The
// export is REFUSED in those cases — blocking was chosen over auto-default
// ids so the user always names their content deliberately.

/**
 * One structured problem found by {@link validateDraftIds}. `scope` +
 * `powerIndex` + `field` let the form editor pin the message to the exact
 * offending input; `message` is the human-readable text shown in the UI.
 */
export interface DraftIssue {
	scope: 'origin' | 'power';
	/** Index into `draft.powers` when `scope === 'power'`. */
	powerIndex?: number;
	/** Draft field key: `namespace` / `path` for origin, `id` for powers. */
	field: string;
	message: string;
}

/**
 * Check the draft's identifiers for problems that would produce a broken
 * or self-colliding datapack: blank origin namespace/path, blank power
 * ids, and duplicate power ids. Returns an empty array when exportable.
 *
 * Whitespace-only values count as blank. Shared by the export gate below
 * and the live form validation (`$lib/stores/originValidation`).
 */
export function validateDraftIds(draft: OriginDraft): DraftIssue[] {
	const issues: DraftIssue[] = [];

	// Raw values, not trimmed ones: the serializer writes them as typed, and one
	// bad id in the shared layer file used to drop every origin in that layer.
	const nsErr = namespaceError(draft.namespace ?? '');
	if (nsErr) {
		issues.push({
			scope: 'origin',
			field: 'namespace',
			message: (draft.namespace ?? '').trim()
				? `Origin namespace ${nsErr}. Fix it on the Identity tab before exporting.`
				: 'Origin namespace is blank — fill it in on the Identity tab before exporting.' 
		});
	}
	const pathErr = pathError(draft.path ?? '');
	if (pathErr) {
		issues.push({
			scope: 'origin',
			field: 'path',
			message: (draft.path ?? '').trim()
				? `Origin path (id) ${pathErr}. Fix it on the Identity tab before exporting.`
				: 'Origin path (id) is blank — a blank path would export a broken origins/.json file. Fill it in on the Identity tab.'
		});
	}
	const layer = draft.layerId ?? '';
	const layerErr = (layer.includes(':') ? namespaceError(layer.split(':')[0]) : null)
		?? resourceIdError(layer) ?? pathError(layer.slice(layer.indexOf(':') + 1));
	for (const file of draft.importedLayers ?? []) {
		if (!validLayerFile(file.file)) {
			issues.push({ scope: 'origin', field: 'layerId', message: 'Invalid layer file ' + file.file });
		}
	}
	if (layerErr) {
		issues.push({ scope: 'origin', field: 'layerId', message: `Layer id "${draft.layerId}" ${layerErr}.` });
	}
	(draft.upgrades ?? []).forEach((u, i) => {
		for (const key of ['advancement', 'origin'] as const) {
			const v = u[key] ?? '';
			const err = v.trim() === '' ? 'is blank' : resourceIdError(v);
			if (err) {
				issues.push({
					scope: 'origin',
					field: 'upgrades',
					message: `Upgrade ${i + 1}: ${key} "${u[key] ?? ''}" ${err}. Fix or remove it on the Upgrades tab.`
				});
			}
		}
	});

	for (const fullId of Object.keys(draft.tierPowerFiles ?? {})) {
		const colon = fullId.indexOf(':');
		const ns = fullId.slice(0, colon);
		const path = fullId.slice(colon + 1);
		if (colon <= 0 || namespaceError(ns) || pathError(path)) {
			issues.push({ scope: 'origin', field: 'tier_powers', message: `Invalid tier power file id "${fullId}".` });
		} else if (ns === draft.namespace && draft.powers.some((p) => p.id === path)) {
			issues.push({ scope: 'origin', field: 'tier_powers',
				message: `A base power would overwrite tier power "${fullId}". Rename the base power in Powers.` });
		}
	}

	const firstIndexById = new Map<string, number>();
	draft.powers.forEach((p, i) => {
		const id = p.id ?? '';
		const label = `Power ${i + 1}`;
		if (p.unfinishedJson !== undefined) {
			issues.push({ scope: 'power', powerIndex: i, field: 'json',
				message: label + ' has unfinished JSON. Fix or restore it in Powers → JSON.' });
		}
		const idErr = pathError(id);
		if (idErr) {
			issues.push({
				scope: 'power',
				powerIndex: i,
				field: 'id',
				message: id.trim()
					? `${label} id "${id}" ${idErr}. Fix it on the Powers tab.`
					: `${label} has a blank id — it would export as a broken powers/.json file. Give it an id on the Powers tab.`
			});
			return;
		}
		const first = firstIndexById.get(id);
		if (first === undefined) {
			firstIndexById.set(id, i);
		} else {
			issues.push({
				scope: 'power',
				powerIndex: i,
				field: 'id',
				message: `${label} reuses the id "${id}" (same as power ${first + 1}) — both would export to powers/${id}.json and overwrite each other. Rename one.`
			});
		}
	});

	return issues;
}

/**
 * Thrown by {@link exportDatapack} when the draft fails
 * {@link validateDraftIds}. Carries the full human-readable issue list so
 * the UI can show every problem at once instead of just the first.
 */
export class ExportValidationError extends Error {
	readonly issues: string[];

	constructor(issues: string[]) {
		super(`Export blocked: ${issues.join(' | ')}`);
		this.name = 'ExportValidationError';
		this.issues = issues;
	}
}

/**
 * Compute a suggested filename for the download. The shell wires this
 * into the `<a download>` attribute. Falls back to a neutral name when
 * the user hasn't filled in a namespaced id yet.
 */
export function suggestedFilename(draft: OriginDraft): string {
	// Draft model stores namespace + path as independent fields (mirroring
	// the in-game Java editor). Treat an empty path the same as an
	// "id not filled in yet" state, even if the namespace has its default.
	const ns = draft.namespace?.trim() ?? '';
	const local = draft.path?.trim() ?? '';
	if (!ns || !local) return FALLBACK_FILENAME;
	return `${ns}_${local}_datapack.zip`;
}

/**
 * Build a complete datapack `.zip` Blob from the current draft.
 * Throws if the serializer rejects the draft.
 *
 * `packFormat` defaults to {@link DEFAULT_PACK_FORMAT} (48, MC 1.21.1).
 * Pass `packFormatFor(targetVersion)` for the selected Minecraft line — the UI's version toggle plumbs the user's
 * choice through here (see `$lib/stores/originDraft.ts`'s
 * `TARGET_VERSIONS`).
 *
 * Throws {@link ExportValidationError} (with the full issue list) when the
 * draft has a blank origin path/namespace, a blank power id, or colliding
 * power ids — see {@link validateDraftIds}.
 */
export async function exportDatapack(
	draft: OriginDraft,
	packFormat: number = DEFAULT_PACK_FORMAT
): Promise<Blob> {
	const idIssues = validateDraftIds(draft);
	if (idIssues.length > 0) {
		throw new ExportValidationError(idIssues.map((i) => i.message));
	}

	const bundle = serializeOrigin(draft);

	const description = (draft.name?.trim() || 'Custom NeoOrigins datapack') +
		' — built with NeoOrigins Web Editor';

	const mcmeta = {
		pack: {
			pack_format: packFormat,
			min_format: packFormat,
			max_format: packFormat,
			description
		}
	};

	const enc = new TextEncoder();
	const entries: Zippable = {
		'pack.mcmeta': enc.encode(JSON.stringify(mcmeta, null, 2)),
		[bundle.originPath]: enc.encode(JSON.stringify(bundle.origin, null, 2))
	};
	for (const layer of bundle.layers) {
		entries[layer.path] = enc.encode(JSON.stringify(layer.json, null, 2));
	}
	for (const power of bundle.powers) {
		entries[power.path] = enc.encode(JSON.stringify(power.json, null, 2));
	}

	const bytes = zipSync(entries);
	return new Blob([bytes], { type: 'application/zip' });
}
