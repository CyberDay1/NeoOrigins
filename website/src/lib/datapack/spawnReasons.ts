import type { TargetMcVersion } from './versions';

const COMMON = [
	'natural', 'chunk_generation', 'spawner', 'structure', 'breeding', 'mob_summoned',
	'jockey', 'event', 'conversion', 'reinforcement', 'triggered', 'bucket',
	'command', 'dispenser', 'patrol', 'trial_spawner'
];

export function spawnReasonsFor(version: TargetMcVersion): string[] {
	return version === '1.21.1'
		? [...COMMON, 'spawn_egg']
		: [...COMMON, 'spawn_item_use', 'load', 'dimension_travel'];
}

/** Resolve aliases without editing the draft when the user switches targets. */
export function selectedReasons(reasons: string[], version: TargetMcVersion): string[] {
	const egg = version === '1.21.1' ? 'spawn_egg' : 'spawn_item_use';
	return [...new Set(reasons.map((reason) => {
		const key = reason.toLowerCase();
		return key === 'spawn_egg' || key === 'spawn_item_use' ? egg : key;
	}))];
}
