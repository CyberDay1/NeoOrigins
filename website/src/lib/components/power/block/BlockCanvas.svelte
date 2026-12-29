<script lang="ts">
	// Scratch/Snap!-style visual editor for the powers array, built on Blockly
	// (Zelos renderer = rounded, interlocking blocks). Block definitions are
	// code-generated from the SAME FieldSpec registry the form editor uses
	// (`blockly/blockRegistry`), so every power/action/condition type is a block
	// whose inputs mirror its schema. Edits flow workspace → `draft.powers` via
	// the serializer (`blockly/blockState`); the workspace is loaded once from
	// the store on mount and is the source of truth while this view is shown.

	import { onMount } from 'svelte';
	import { base } from '$app/paths';
	import { get, type Writable } from 'svelte/store';
	import { draft as originDraftStore, type PowerDraft } from '$lib/stores/originDraft';
	import { palette } from '$lib/stores/themeStore';
	import { powerMoves, resolvePowerReferences, rewriteReferences, type PowerReferenceDraft } from '$lib/schema/powerReferences';
	import type { RefSchemas } from '$lib/schema/refSchemaContext';
	import {
		buildBlockRegistry,
		buildBlocklyTheme,
		regKey,
		type BlockRegistry
	} from '$lib/blockly/blockRegistry';
	import {
		draftToState,
		stateToDraft,
		syncPowerBlocks,
		powerBlockId,
		type AuthoredFields
	} from '$lib/blockly/blockState';

	// The mob editor passes its own draft. Both editors keep reference metadata.
	let {
		powerSchema,
		refSchemas,
		powersStore = originDraftStore as unknown as Writable<{ powers: PowerDraft[] }>
	}: {
		powerSchema: object;
		refSchemas: RefSchemas;
		powersStore?: Writable<{ powers: PowerDraft[] }>;
	} = $props();

	let host: HTMLDivElement;
	let status = $state<'init' | 'ready' | 'error'>('init');
	let errorMsg = $state('');
	// Powers whose type isn't in the schema (custom packs) can't be drawn as
	// blocks. We preserve them untouched on save and warn rather than drop them.
	let unsupported = $state<string[]>([]);

	// Hoisted so the palette `$effect` below can recolour the live canvas.
	// Blockly is loaded dynamically; `blocklyMod` holds the resolved module and
	// `workspace` the injected instance once `onMount` finishes wiring them.
	let appliedPalette: string | undefined;
	let blocklyMod: typeof import('blockly') | null = null;
	let workspace: import('blockly').WorkspaceSvg | null = null;

	onMount(() => {
		let disposed = false;
		let flush: (() => void) | undefined;
		let loading = false;

		(async () => {
			try {
				const Blockly = await import('blockly');
				if (disposed) return;
				blocklyMod = Blockly;

				// Build the registry with the CURRENT palette so the first paint
				// matches the persisted choice; the `$effect` keeps it in sync after.
				const current = get(palette);
				appliedPalette = current;
				const reg: BlockRegistry = buildBlockRegistry(powerSchema, refSchemas, current);
				// Definitions are static per session — register once globally.
				Blockly.common.defineBlocksWithJsonArray(
					reg.defs.filter((def) => !Blockly.Blocks[(def as { type: string }).type])
				);

				workspace = Blockly.inject(host, {
					toolbox: reg.toolbox as import('blockly').utils.toolbox.ToolboxDefinition,
					renderer: 'zelos',
					media: base + '/blockly-media/',
					theme: buildBlocklyTheme(Blockly, current),
					trashcan: true,
					zoom: { controls: true, wheel: true, startScale: 0.85, minScale: 0.4, maxScale: 1.5 },
					move: { scrollbars: true, drag: true, wheel: false },
					grid: { spacing: 24, length: 2, colour: 'rgba(255,255,255,0.05)', snap: false }
				});

				const initial: PowerReferenceDraft = get(powersStore);
				const initialPowers = initial.powers;
				// Off-schema power types can't be rendered — set them aside so the
				// canvas neither shows nor clobbers them, and re-attach on save AT
				// THEIR ORIGINAL INDEX (powers order is authored data).
				const preserved = initialPowers
					.map((p, at) => ({ p, at }))
					.filter(({ p }) => !reg.blockTypeForId.has(regKey('power', p.type)));
				unsupported = preserved.map(({ p }) => p.id || p.type);

				// Renderable powers can still carry fields the schema doesn't model
				// (legacy-alias types whose runtime fields have no schema branch).
				// Snapshot each power's original fields keyed by its deterministic
				// block id so the serializer can overlay modeled edits onto them
				// rather than rebuilding from scratch and dropping the rest. Index
				// must match draftToState's enumeration of the same array.
				const preserveByBlockId = new Map<string, Record<string, unknown>>();
				const originalIds = new Map<string, string>();
				initialPowers.forEach((p, i) => {
					if (reg.blockTypeForId.has(regKey('power', p.type))) {
						const blockId = powerBlockId(i);
						preserveByBlockId.set(blockId, p.fields ?? {});
						const ref = p.referenceId ?? (initial.namespace && p.id && initial.namespace + ':' + p.id);
						if (ref) originalIds.set(blockId, ref);
					}
				});

				// Which keys each block was really built from. A Blockly widget always
				// shows SOMETHING, so without this an optional field the author never
				// wrote would read back as an explicit value on the first edit (e.g.
				// `modify_damage.set_total: 0` = total immunity). Built once here and
				// reused by every push, so the canvas can't drift into inventing keys.
				const authored: AuthoredFields = new Map();

				// Initial load from the current draft.
				loading = true;
				Blockly.serialization.workspaces.load(
					draftToState(reg, get(powersStore).powers, authored) as object,
					workspace
				);
				// The draft positions are only an ordering hint. Nested lists can
				// make a block much taller than the initial step between powers.
				// Arrange once after rendering, without recording a user edit.
				await Blockly.renderManagement.finishQueuedRenders();
				if (disposed) return;
				Blockly.Events.disable();
				try {
					let y = 32;
					for (const block of workspace.getTopBlocks(true)) {
						const position = block.getRelativeToSurfaceXY();
						block.moveBy(32 - position.x, y - position.y);
						y += block.getHeightWidth().height + 48;
					}
				} finally {
					Blockly.Events.enable();
				}
				loading = false;
				status = 'ready';

				let lastPowers = initialPowers;
				const pushToStore = () => {
					// A reset or ZIP import may already have replaced the entire draft.
					if (!workspace || get(powersStore).powers !== lastPowers) return;
					const ws = Blockly.serialization.workspaces.save(workspace) as Parameters<
						typeof stateToDraft
					>[1];
					const powers = stateToDraft(reg, ws, preserveByBlockId, authored, originalIds);
					// Re-insert the unrenderable powers where they were. `preserved` is
					// in ascending original order, so sequential splices rebuild the
					// original interleaving; the clamp covers blocks added/removed.
					const merged = [...powers];
					for (const { p, at } of preserved) merged.splice(Math.min(at, merged.length), 0, p);
					powersStore.update((d: PowerReferenceDraft) => {
						const pending = { ...d, powers: merged };
						const moves = powerMoves(pending);
						const next = resolvePowerReferences(pending, moves);
						if (moves && d.namespace) {
							// Reflect the same edit in the live fields without creating
							// another edit or a second undo step. Track new blocks too.
							Blockly.Events.disable();
							try {
								syncPowerBlocks(ws, d.namespace, originalIds, moves, (id, name, value) => {
									const block = workspace?.getBlockById(id);
									if (!block) return;
									if (name === null) block.data = value;
									else block.setFieldValue(value, name);
								});
							} finally {
								Blockly.Events.enable();
							}
							if (moves.size) {
								for (const [id, fields] of preserveByBlockId) {
									preserveByBlockId.set(id, rewriteReferences(fields, moves) as typeof fields);
								}
								for (const entry of preserved) {
									entry.p = next.powers[merged.indexOf(entry.p)];
								}
							}
						}
						lastPowers = next.powers;
						return next;
					});
				};

				workspace.addChangeListener((event: import('blockly').Events.Abstract) => {
					if (disposed || loading || event.isUiEvent || event.type === Blockly.Events.FINISHED_LOADING || flush) return;
					// Batch synchronous Blockly events without the old 250ms window
					// where a view switch or export silently lost the last edit.
					flush = pushToStore;
					queueMicrotask(() => {
						flush?.();
						flush = undefined;
					});
				});
			} catch (e) {
				errorMsg = e instanceof Error ? e.message : String(e);
				status = 'error';
			}
		})();

		return () => {
			disposed = true;
			flush?.();
			flush = undefined;
			workspace?.dispose();
			workspace = null;
			blocklyMod = null;
		};
	});

	// Live palette recolour. Blockly bakes block colour in JS at definition
	// time and won't react to a CSS var change, so on a palette toggle we
	// rebuild a Blockly.Theme (whose blockStyles map each kind's style name to
	// the new colour) and swap it in with setTheme — the canvas recolours
	// immediately without redefining or reloading blocks. setTheme only touches
	// the canvas, so we ALSO rebuild the toolbox (whose category bars carry the
	// palette colour) and push it with updateToolbox; otherwise the flyout would
	// keep stale colours. Reading `$palette` registers the dependency; guarded
	// until the workspace is ready.
	$effect(() => {
		const active = $palette;
		if (status !== 'ready' || !workspace || !blocklyMod || active === appliedPalette) return;
		appliedPalette = active;
		workspace.setTheme(buildBlocklyTheme(blocklyMod, active));
		const reg = buildBlockRegistry(powerSchema, refSchemas, active);
		workspace.updateToolbox(reg.toolbox as import('blockly').utils.toolbox.ToolboxDefinition);
	});
</script>

<div class="canvas-wrap">
	{#if status === 'error'}
		<p class="err">Could not start the block editor: {errorMsg}</p>
	{/if}
	{#if unsupported.length > 0}
		<p class="warn">
			{unsupported.length}
			{unsupported.length === 1 ? 'power uses' : 'powers use'} a type this editor has no form for and
			can't be shown as blocks ({unsupported.join(', ')}). They're kept unchanged. Use JSON to edit them.
		</p>
	{/if}
	<div
		class="canvas"
		bind:this={host}
		role="region"
		aria-label="Visual block editor for powers — drag blocks from the palette to build powers, conditions and actions"
	></div>
	{#if status === 'ready'}
		<p class="hint">
			Drop round conditions into matching slots. For more than two checks, drag another
			condition slot from the same category. Stack actions directly. Find text and equipment
			rows under List entries. Only blocks connected to a power are saved.
		</p>
	{/if}
</div>

<style>
	.canvas-wrap {
		display: flex;
		flex-direction: column;
		gap: var(--space-2);
	}
	.canvas {
		width: 100%;
		height: 70vh;
		min-height: 460px;
		border: 1px solid var(--color-border);
		border-radius: var(--radius-md);
		overflow: hidden;
		background: var(--color-bg);
	}
	.canvas :global(.blocklySvg) {
		background-color: var(--color-bg);
	}
	.hint {
		margin: 0;
		color: var(--color-text-muted);
		font-size: 0.78rem;
	}
	.err {
		margin: 0;
		color: var(--color-danger);
		font-size: 0.85rem;
	}
	.warn {
		margin: 0;
		padding: var(--space-2) var(--space-3);
		background: var(--color-warning-subtle);
		border: 1px solid color-mix(in srgb, var(--color-warning) 40%, var(--color-border));
		border-radius: var(--radius-md);
		color: var(--color-text);
		font-size: 0.8rem;
	}
	/* Blockly injects fixed-position widgets (flyout, dropdowns) — make sure our
	 * dark surface doesn't bleed into their text. Scoped tweaks only. */
	:global(.blocklyToolboxDiv) {
		background: var(--color-surface);
	}
</style>
