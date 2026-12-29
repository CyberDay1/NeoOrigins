import { get, writable, type Writable } from 'svelte/store';
import { DEFAULT_TARGET_VERSION, TARGET_VERSIONS, type TargetMcVersion } from '../datapack/versions';
import { autosave } from './autosave';

interface Snapshot<D, Tab> {
	draft: D;
	targetVersion: TargetMcVersion;
	activeTab: Tab;
}

/** One storage entry per editor. The live draft and its single recovery copy
 * commit together so a quota error can never leave only the replacement. */
export function editorPersistence<D, Tab extends string>(
	key: string, fresh: () => D, draft: Writable<D>, targetVersion: Writable<TargetMcVersion>,
	activeTab: Writable<Tab>, initialTab: Tab,
	validDraft: (d: unknown) => d is D, validTab: (t: unknown) => t is Tab
) {
	type State = Snapshot<D, Tab>;
	type Stored = State & { previous?: State };
	const save = autosave<Stored>(key, 300);
	const hasPrevious = writable(false);
	let previous: State | undefined;
	let initialized = false;
	let updating = false;

	function current(): State {
		return { draft: get(draft), targetVersion: get(targetVersion), activeTab: get(activeTab) };
	}

	function decode(value: unknown): State | undefined {
		if (!value || typeof value !== 'object') return;
		const fields = value as Partial<State>;
		if (!validDraft(fields.draft)) return;
		const version = TARGET_VERSIONS.find((v) => v.id === fields.targetVersion);
		return {
			draft: fields.draft,
			targetVersion: version?.id ?? DEFAULT_TARGET_VERSION,
			activeTab: validTab(fields.activeTab) ? fields.activeTab : initialTab
		};
	}

	function apply(next: State, backup?: State) {
		updating = true;
		try {
			previous = backup;
			hasPrevious.set(!!backup);
			draft.set(next.draft);
			targetVersion.set(next.targetVersion);
			activeTab.set(next.activeTab);
		} finally {
			updating = false;
		}
	}

	function initPersistence() {
		if (typeof window === 'undefined' || initialized) return;
		initialized = true;
		window.addEventListener('pagehide', save.flush);
		try {
			const raw = localStorage.getItem(key);
			if (raw) {
				const stored = JSON.parse(raw);
				const next = decode(stored);
				if (next) apply(next, decode(stored.previous));
			}
		} catch {
			// A corrupt entry or disabled storage must not prevent editing.
		}
		const schedule = () => {
			if (!updating) save.schedule({ ...current(), previous });
		};
		// Store subscriptions synchronously deliver their initial values. Do not
		// replace an unreadable save with an untouched blank on page load.
		updating = true;
		try {
			draft.subscribe(schedule);
			targetVersion.subscribe(schedule);
			activeTab.subscribe(schedule);
		} finally {
			updating = false;
		}
	}

	function commit(next: State, backup?: State) {
		const data = JSON.stringify({ ...next, previous: backup });
		try {
			localStorage.setItem(key, data);
		} catch {
			if (backup) {
				throw new Error('Could not save a recovery copy in this browser. Your current draft is unchanged.');
			}
			// With a blank editor there is no work to lose. Retain in-memory
			// import for private browsers after an explicit storage warning.
			if (!window.confirm('This browser cannot autosave. Open the import in memory only? Download a ZIP before leaving.')) return false;
		}
		save.cancel(); // a keystroke from before the import must never win the debounce
		apply(next, JSON.parse(data).previous);
		return true;
	}

	function replaceDraft(result: { draft: D; targetVersion: TargetMcVersion; warnings: string[] }) {
		const live = current(); // read even edits made while the ZIP was loading
		const dirty = live.targetVersion !== DEFAULT_TARGET_VERSION ||
			JSON.stringify(live.draft) !== JSON.stringify(fresh());
		const notices = result.warnings.slice(0, 4);
		if (result.warnings.length > notices.length) notices.push('More warnings will appear in the editor.');
		if (dirty) notices.push('Replace this draft? You can restore it with Restore previous. This replaces any older recovery copy.');
		else if (notices.length) notices.push('Continue with this import?');
		if (notices.length && !window.confirm(notices.join('\n\n'))) return false;
		return commit({ draft: result.draft, targetVersion: result.targetVersion, activeTab: initialTab },
			dirty ? live : previous);
	}

	function restorePrevious() {
		if (!previous || !window.confirm('Restore the previous draft? The current draft will take its place as the recovery copy.')) return false;
		return commit(previous, current());
	}

	function clearPersistedDraft() {
		if (typeof window === 'undefined') return;
		localStorage.removeItem(key);
		save.cancel();
		window.location.reload();
	}

	return { initPersistence, flushDraft: save.flush, clearPersistedDraft, hasPrevious, replaceDraft, restorePrevious };
}
