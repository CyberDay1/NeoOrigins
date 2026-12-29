import type { PowerDraft } from '../stores/originDraft';
import { serializePower } from './originSerializer';

export type JsonEdit = { power: PowerDraft; error?: string };

/** The path comes from the power id input, separate from any "id" inside the file. */
export function powerText(power: PowerDraft): string {
	return power.unfinishedJson ?? JSON.stringify(serializePower(power, '').json, null, 2);
}

// A form uses blanks as placeholders. Preserve blanks supplied explicitly by a
// JSON author or an imported file, including those inside an addon object.
export function filePower(id: string, type: string, fields: PowerDraft['fields']): PowerDraft {
	const power: PowerDraft = { id, type, fields };
	const pruned = serializePower(power, '').json;
	const literal = Object.keys(fields).filter((k) => JSON.stringify(fields[k]) !== JSON.stringify(pruned[k]));
	if (literal.length) power.literalFields = literal;
	return power;
}

export function editPower(power: PowerDraft, text: string): JsonEdit {
	const invalid = (error: string) => ({ power: { ...power, unfinishedJson: text }, error });
	try {
		const body = JSON.parse(text, (_, v) => {
			if (typeof v === 'number' && !Number.isFinite(v)) throw new Error('Number out of range.');
			return v;
		});
		if (body === null || typeof body !== 'object' || Array.isArray(body)) {
			return invalid('Enter one power as a JSON object.');
		}
		const { type, ...fields } = body;
		if (typeof type !== 'string' || !type.trim()) {
			return invalid('Include a nonempty "type" string, such as "neoorigins:resource".');
		}
		const edited = filePower(power.id, type, fields);
		if (power.referenceId) edited.referenceId = power.referenceId;
		return { power: edited };
	} catch (e) {
		return invalid(e instanceof Error ? e.message : 'Invalid JSON.');
	}
}

export function lastValidPower(power: PowerDraft): PowerDraft {
	const { unfinishedJson, ...valid } = power;
	return valid;
}
