// Mob-origin datapack `.zip` export.
//
// Lowers the in-memory `MobOriginDraft` via `serializeMobOrigin` and packs
// the result into a zip with `fflate`. Layout:
//
//   pack.mcmeta
//   data/<ns>/origins/mob_origins/<localId>.json
//   data/<ns>/origins/powers/<powerLocalId>.json   (one per power)
//
// Unlike the player origin export there is NO layer-extension file — mob
// origins are loaded directly from the `mob_origins/` folder by
// MobOriginDataManager (no layer-merge step).

import { zipSync, type Zippable } from 'fflate';

import { serializeMobOrigin } from '$lib/schema/mobOriginSerializer';
import type { MobOriginDraft } from '$lib/stores/mobOriginDraft';
import { ExportValidationError } from './export';
import { namespaceError, pathError, resourceIdError } from './ids';
import { targetVersionForPackFormat, DEFAULT_TARGET_VERSION } from './versions';
import { selectedReasons, spawnReasonsFor } from './spawnReasons';

/** Default datapack pack_format for MC 1.21.1 — see datapack/export.ts. */
const DEFAULT_PACK_FORMAT = 48;

/** Default filename used when the draft has no namespaced id yet. */
const FALLBACK_FILENAME = 'neoorigins_mob_origin_datapack.zip';

/** Suggested download filename. Falls back when the id isn't filled in. */
export function suggestedFilename(draft: MobOriginDraft): string {
	const ns = draft.namespace?.trim() ?? '';
	const local = draft.path?.trim() ?? '';
	if (!ns || !local) return FALLBACK_FILENAME;
	return `${ns}_${local}_mob_origin_datapack.zip`;
}

/** Id problems that would make the loader skip this mob origin or one of its powers. */
export function validateMobDraftIds(draft: MobOriginDraft): string[] {
	const issues: string[] = [];
	const nsErr = namespaceError(draft.namespace ?? '');
	if (nsErr) issues.push(`Namespace ${nsErr}.`);
	const pathErr = pathError(draft.path ?? '');
	if (pathErr) issues.push(`Path (id) ${pathErr}.`);
	const type = draft.targetEntityType.trim();
	const tag = draft.targetEntityTag.trim();
	const types = draft.targetEntityTypes.map((id) => id.trim());
	if (Number(!!type) + Number(!!tag) + Number(types.length > 0) !== 1) {
		issues.push('Choose one target in Identity. Use an entity type, tag or list of types.');
	}
	for (const id of [...types, ...(type ? [type] : []), ...(tag ? [tag.replace(/^#/, '')] : [])]) {
		if (!id || id.endsWith(':') || resourceIdError(id)) issues.push(`Invalid mob target "${id}" in Identity.`);
	}
	const seen = new Set<string>();
	draft.powers.forEach((p, i) => {
		if (p.unfinishedJson !== undefined) {
			issues.push('Power ' + (i + 1) + ' has unfinished JSON. Fix or restore it in Powers → JSON.');
		}
		const err = pathError(p.id ?? '');
		if (err) issues.push(`Power ${i + 1} id "${p.id ?? ''}" ${err}.`);
		else if (seen.has(p.id)) issues.push(`Power ${i + 1} reuses the id "${p.id}" — both would write powers/${p.id}.json.`);
		seen.add(p.id);
	});
	return issues;
}

/**
 * Build a complete mob-origin datapack `.zip` Blob from the current draft.
 * `packFormat` defaults to 48 (MC 1.21.1); pass 101 for MC 26.1.2, 107 for MC 26.2, 121 for MC 26.3 or 129 for MC 26.4.
 */
export async function exportMobDatapack(
	draft: MobOriginDraft,
	packFormat: number = DEFAULT_PACK_FORMAT
): Promise<Blob> {
	const version = targetVersionForPackFormat(packFormat) ?? DEFAULT_TARGET_VERSION;
	const issues = validateMobDraftIds(draft);
	if (draft.spawnRulesEnabled) {
		const allowed = spawnReasonsFor(version);
		for (const reason of selectedReasons(draft.spawnReasons, version)) {
			if (!allowed.includes(reason)) {
				issues.push(`Remove "${reason}" in Spawn Rules or change the Minecraft ${version} target.`);
			}
		}
	}
	if (issues.length > 0) throw new ExportValidationError(issues);
	const bundle = serializeMobOrigin(draft, version);

	const description =
		(draft.name?.trim() || 'Custom NeoOrigins mob origin') +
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
		[bundle.mobOriginPath]: enc.encode(JSON.stringify(bundle.mobOrigin, null, 2))
	};
	for (const power of bundle.powers) {
		entries[power.path] = enc.encode(JSON.stringify(power.json, null, 2));
	}

	const bytes = zipSync(entries);
	return new Blob([bytes], { type: 'application/zip' });
}
