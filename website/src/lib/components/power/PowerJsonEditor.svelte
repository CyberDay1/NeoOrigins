<script lang="ts">
	import { untrack } from 'svelte';
	import type { PowerDraft } from '$lib/stores/originDraft';
	import { editPower, lastValidPower, powerText } from '$lib/schema/powerJson';

	let { power, index, onChange, onRemove, onDuplicate }: {
		power: PowerDraft;
		index: number;
		onChange: (next: PowerDraft) => void;
		onRemove: () => void;
		onDuplicate: () => void;
	} = $props();

	// Keep the author's spacing and caret while editing. The store holds parsed
	// data plus the exact unfinished text only while a syntax error exists.
	let text = $state(untrack(() => powerText(power)));
	let lastSerialized = $state(untrack(() => powerText(power)));
	let editor: HTMLTextAreaElement;

	let error = $state(untrack(() => power.unfinishedJson === undefined ? '' : editPower(power, text).error ?? ''));
	let status = $state('');
	const inputId = $derived('power-json-' + index);

	// A rename in a different card can update a resource or power ID here.
	// Keep local whitespace and the caret when the stored content is unchanged.
	$effect(() => {
		const current = powerText(power);
		if (current !== lastSerialized) {
			lastSerialized = current;
			text = current;
			status = '';
		}
	});
	function change(value: string) {
		text = value;
		status = '';
		const result = editPower(power, value);
		error = result.error ?? '';
		lastSerialized = powerText(result.power);
		onChange(result.power);
	}

	function restore() {
		const valid = lastValidPower(power);
		text = lastSerialized = powerText(valid);
		error = status = '';
		onChange(valid);
	}

	async function copy() {
		try {
			await navigator.clipboard.writeText(text);
			status = 'Copied';
		} catch {
			editor.focus();
			editor.select();
			status = 'Text selected. Use your copy shortcut.';
		}
	}
</script>

<article aria-label={'Power ' + (index + 1)}>
	<header>
		<label>Power id
			<input type="text" value={power.id} spellcheck="false" autocomplete="off"
				oninput={(e) => onChange({ ...power, id: e.currentTarget.value })} />
		</label>
		<div class="tools">
			<button type="button" onclick={copy}>Copy JSON</button>
			<button type="button" onclick={() => { text = powerText(power); status = ''; }} disabled={!!error}>Format</button>
			<button type="button" onclick={onDuplicate} disabled={!!error}>Duplicate</button>
			<button type="button" class="remove" onclick={onRemove}>Remove</button>
		</div>
	</header>
	<textarea bind:this={editor} id={inputId} aria-label={'JSON for ' + (power.id || 'power ' + (index + 1))}
		aria-invalid={!!error} aria-describedby={inputId + '-status'} spellcheck="false" autocapitalize="off"
		rows={Math.min(24, Math.max(7, text.split('\n').length + 1))}
		value={text} oninput={(e) => change(e.currentTarget.value)}></textarea>
	<div id={inputId + '-status'} class="feedback" role="status">
		{#if error}
			<span class="error">{error}</span>
			<button type="button" onclick={restore}>Restore last valid JSON</button>
		{:else}
			<span>{power.type}</span>
		{/if}
		{#if status}<span>{status}</span>{/if}
	</div>
</article>

<style>
	article {
		border: 1px solid var(--color-border);
		border-radius: var(--radius-md);
		background: var(--color-surface);
		overflow: hidden;
	}
	header, .feedback, label, .tools {
		display: flex;
		align-items: center;
		flex-wrap: wrap;
		gap: var(--space-2);
	}
	header, .feedback { padding: var(--space-3); justify-content: space-between; }
	label { font-size: 0.875rem; font-weight: 600; flex: 1; }
	input, textarea, button {
		color: var(--color-text);
		background: var(--color-bg);
		border: 1px solid var(--color-border);
		padding: 0.45rem 0.65rem;
		border-radius: var(--radius-sm);
	}
	input { font-family: var(--font-mono); min-width: 10rem; flex: 1; }
	textarea {
		width: 100%;
		box-sizing: border-box;
		display: block;
		border-radius: 0;
		resize: vertical;
		padding: var(--space-3);
		tab-size: 2;
		font: 0.9rem/1.55 var(--font-mono);
	}
	textarea[aria-invalid='true'] { border-color: var(--color-danger); }
	button { cursor: pointer; font-size: 0.82rem; }
	button:hover:enabled { background: var(--color-surface-hover); }
	button:disabled { cursor: default; opacity: 0.55; }
	.feedback { font-size: 0.82rem; color: var(--color-text-muted); overflow-wrap: anywhere; }
	.remove, .error { color: var(--color-danger); }
</style>
