<script lang="ts">
	import type { FormFieldSpec } from '$lib/schema/FormFieldSpec';
	import { mirrorSeedFor } from '$lib/schema/fieldSeed';
	import FieldRow from '$lib/widgets/FieldRow.svelte';

	let {
		field,
		value,
		onUpdate
	}: {
		field: FormFieldSpec;
		value: unknown;
		onUpdate: (v: unknown) => void;
	} = $props();

	// Unset fields need a display value for leaf bindings. Forward only actual
	// edits. A second reactive copy can publish defaults or stale values back
	// into the power when a nested form mounts or its type changes.
	const display = $derived(value === undefined ? mirrorSeedFor(field) : value);
</script>

<FieldRow {field} bind:value={() => display, onUpdate} />
