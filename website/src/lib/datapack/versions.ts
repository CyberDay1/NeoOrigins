// Version choices set pack metadata and the mob spawn reason vocabulary.
// Power types and addon JSON remain author-controlled.
export type TargetMcVersion = '1.21.1' | '26.1' | '26.2' | '26.3' | '26.4';

export interface TargetVersionOption {
	id: TargetMcVersion;
	label: string;
	packFormat: number;
}

export const TARGET_VERSIONS: readonly TargetVersionOption[] = [
	{ id: '1.21.1', label: 'MC 1.21.1', packFormat: 48 },
	{ id: '26.1', label: 'MC 26.1.2', packFormat: 101 },
	{ id: '26.2', label: 'MC 26.2', packFormat: 107 },
	{ id: '26.3', label: 'MC 26.3', packFormat: 121 },
	{ id: '26.4', label: 'MC 26.4 (beta)', packFormat: 129 }
] as const;

export const DEFAULT_TARGET_VERSION: TargetMcVersion = '1.21.1';

export function packFormatFor(version: TargetMcVersion): number {
	return TARGET_VERSIONS.find((v) => v.id === version)?.packFormat ?? 48;
}

/** Accept format 84 from older editor exports, but re-export with 101. */
export function targetVersionForPackFormat(format: unknown): TargetMcVersion | undefined {
	return format === 84 ? '26.1' : TARGET_VERSIONS.find((v) => v.packFormat === format)?.id;
}

/** Modern packs may omit pack_format and use a major or [major, minor] instead. */
export function importedFormat(meta: unknown): unknown {
	const pack = (meta as { pack?: Record<string, unknown> } | null)?.pack;
	const format = pack?.pack_format ?? pack?.min_format ?? pack?.max_format;
	return Array.isArray(format) ? format[0] : format;
}
