/** Coalesce keystrokes, but commit the latest draft before a refresh. */
export function autosave<T>(key: string, delay: number) {
	let pending: T | undefined;
	let timer: ReturnType<typeof setTimeout> | undefined;

	function cancel() {
		clearTimeout(timer);
		timer = undefined;
		pending = undefined;
	}

	function flush() {
		if (pending === undefined) return;
		try {
			localStorage.setItem(key, JSON.stringify(pending));
		} catch {
			// Editing still works with storage disabled or over quota.
		}
		cancel();
	}

	function schedule(snapshot: T) {
		clearTimeout(timer);
		pending = snapshot;
		timer = setTimeout(flush, delay);
	}

	return { cancel, flush, schedule };
}
