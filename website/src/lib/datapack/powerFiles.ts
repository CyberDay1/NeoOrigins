import { filePower } from '../schema/powerJson';
import type { PowerDraft } from '../stores/originDraft';

// The legacy singular folder overlaps with nested Origins ids. Match the
// game's PowerFileReader so an origin named power/foo stays an origin.
export function isSingularPower(body: unknown): boolean {
	return !!body && typeof body === 'object' && 'type' in body && !('powers' in body);
}

type Files = Record<string, Uint8Array>;

export function readPowerFile(
	files: Files,
	powerNs: string,
	powerLocalId: string,
	parseJson: (files: Files, key: string) => unknown
): unknown {
	const root = `data/${powerNs}/`;
	const file = `/${powerLocalId}.json`;
	const key = ['origins/powers', 'powers'].map((path) => root + path + file)
		.find((k) => k in files);
	const singular = root + 'origins/power' + file;
	const body = key ? parseJson(files, key)
		: powerNs !== 'neoorigins' && singular in files ? parseJson(files, singular) : undefined;
	return key || isSingularPower(body) ? body : undefined;
}

export function importPowerFiles(
	draft: { powers: PowerDraft[]; externalPowers?: string[]; externalPowerPositions?: number[] },
	files: Files,
	namespace: string,
	powerRefs: unknown[],
	parseJson: (files: Files, key: string) => unknown,
	warnings: string[]
): void {
	const powers: PowerDraft[] = [];
	// Refs with no file in the zip. These are legitimate — a pack may grant a
	// power that ships in the mod (`neoorigins:*`) or in another datapack — so
	// they are carried through to the export rather than dropped, or the round
	// trip would quietly strip grants and leave a weaker origin that still loads.
	const externalPowers: string[] = [];
	const externalPowerPositions: number[] = [];
	for (const ref of powerRefs) {
		if (typeof ref !== 'string' || !ref.includes(':')) {
			warnings.push(`Skipped malformed power reference ${JSON.stringify(ref)}.`);
			continue;
		}
		const colon = ref.indexOf(':');
		const powerNs = ref.slice(0, colon);
		const powerLocalId = ref.slice(colon + 1);
		const body = readPowerFile(files, powerNs, powerLocalId, parseJson);
		if (body === undefined) {
			externalPowerPositions.push(powers.length + externalPowers.length);
			externalPowers.push(ref);
			continue;
		}
		const { type, ...fields } = (body ?? {}) as Record<string, unknown>;
		if (typeof type !== 'string' || !type.trim()) {
			warnings.push(`Power "${ref}" has no "type" field — skipped.`);
			continue;
		}
		if (powerNs !== namespace) {
			warnings.push(
				`Power "${ref}" lives in a different namespace than the origin; ` +
					`it will be re-exported under "${namespace}:${powerLocalId}".`
			);
		}
		powers.push(filePower(powerLocalId, type, fields));
	}
	draft.powers = powers;
	if (externalPowers.length > 0) {
		draft.externalPowers = externalPowers;
		draft.externalPowerPositions = externalPowerPositions;
		warnings.push(
			`${externalPowers.length} power reference` +
				`${externalPowers.length === 1 ? ' has' : 's have'} no power file in this ` +
				`datapack (${externalPowers.join(', ')}) — most likely built into the mod ` +
				`or another pack. They stay in the origin's power list on export, but you ` +
				`can't edit them here.`
		);
	}
}
