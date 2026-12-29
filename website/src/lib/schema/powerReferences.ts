import type { PowerDraft } from '../stores/originDraft';
import { namespaceError, pathError } from '../datapack/ids';

export type PowerReferenceDraft = {
	namespace?: string;
	powers: PowerDraft[];
	extras?: Record<string, unknown>;
	tierPowerFiles?: Record<string, { type: string; [key: string]: unknown }>;
};

// These keys name power definitions. Other IDs (item, type, grant_id, origin)
// and arbitrary author text must stay untouched, even for an exact string match.
const refs = new Set([
	'power', 'powers', 'power_id', 'inner_power', 'resource', 'resource_id',
	'resource_cost', 'cooldown_resource', 'resource_power'
]);

export function rewriteReferences(value: unknown, rename: ReadonlyMap<string, string>, key = '', tier = false): unknown {
	if (typeof value === 'string') {
		return refs.has(key) || (tier && (key === 'add' || key === 'remove'))
			? rename.get(value) ?? value : value;
	}
	if (Array.isArray(value)) return value.map((child) => rewriteReferences(child, rename, key, tier));
	if (!value || typeof value !== 'object') return value;
	return Object.fromEntries(Object.entries(value).map(([field, child]) =>
		[field, rewriteReferences(child, rename, field, key === 'tier_powers')]));
}

/** Plan fully qualified moves in one pass. An incomplete or duplicate input
 * keeps its last valid reference ID until a unique destination is available. */
export function powerMoves(draft: PowerReferenceDraft): Map<string, string> | null {
	const ns = draft.namespace;
	if (!ns || namespaceError(ns)) return null;
	const moves = new Map<string, string>();
	const destinations = new Set(Object.keys(draft.tierPowerFiles ?? {}));
	const sources = new Set<string>();
	for (const power of draft.powers) {
		const old = power.referenceId;
		const next = ns + ':' + power.id;
		// Defer an ambiguous batch. Once the draft is valid, a chain or a swap
		// must replace every reference exactly once against the original IDs.
		if (power.unfinishedJson !== undefined || pathError(power.id) || destinations.has(next)) return null;
		destinations.add(next);
		if (!old) continue;
		if (sources.has(old)) return null;
		sources.add(old);
		if (old !== next) moves.set(old, next);
	}
	return moves;
}

export function resolvePowerReferences<T extends PowerReferenceDraft>(draft: T, moves = powerMoves(draft)): T {
	if (!moves?.size) return draft;
	const rewrite = <V>(value: V): V => rewriteReferences(value, moves) as V;
	return {
		...draft,
		powers: draft.powers.map((power) => ({
			...power,
			...(power.referenceId && { referenceId: moves.get(power.referenceId) ?? power.referenceId }),
			fields: rewrite(power.fields)
		})),
		...(draft.extras && { extras: rewrite(draft.extras) }),
		...(draft.tierPowerFiles && { tierPowerFiles: rewrite(draft.tierPowerFiles) })
	};
}

export function renamePower<T extends PowerReferenceDraft>(draft: T, index: number, id: string): T {
	const power = draft.powers[index];
	if (!power || power.id === id) return draft;
	const old = power.referenceId ?? (draft.namespace && !pathError(power.id)
		? draft.namespace + ':' + power.id : undefined);
	return resolvePowerReferences({
		...draft,
		powers: draft.powers.map((p, i) => i === index ? { ...p, id, referenceId: old } : p)
	});
}
