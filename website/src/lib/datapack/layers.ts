import type { OriginDraft } from '../stores/originDraft';
import { namespaceError, pathError } from './ids';

type Body = Record<string, unknown>;
export interface ImportedLayer {
	file: string;
	originId: string;
	body: Body;
}
export interface LayerFile {
	path: string;
	json: Body;
}

// Keep the real source directory as well as the namespace. In particular an
// addition must never become a standalone definition on the next export.
const LAYER = /^data\/([^/]+)\/(origins\/origin_layers|origin_layers|origins\/layer_additions|origins\/layer)\/(.+)\.json$/;
const object = (v: unknown): v is Body => !!v && typeof v === 'object' && !Array.isArray(v);

export function validLayerFile(path: unknown): path is string {
	if (typeof path !== 'string') return false;
	const match = path.match(LAYER);
	return !!match && !namespaceError(match[1]) && !pathError(match[3]);
}

/** Autosaves can predate layer preservation, but any saved layer must be usable. */
export function validImportedLayers(value: unknown): value is ImportedLayer[] | undefined {
	return value === undefined || (Array.isArray(value) && value.every((layer) =>
		object(layer) && validLayerFile(layer.file) && typeof layer.originId === 'string' &&
		object(layer.body) && Array.isArray(layer.body.origins)
	));
}

function members(entry: unknown): string[] {
	if (typeof entry === 'string') return [entry];
	if (!object(entry)) return [];
	const ids = Array.isArray(entry.origins) ? entry.origins.filter((v) => typeof v === 'string') : [];
	if (typeof entry.origin === 'string') ids.push(entry.origin);
	return ids;
}

/** Index explicit nested memberships once, even for a ZIP with many legacy files. */
export function layerMembers(files: string[], read: (key: string) => unknown): Set<string> {
	const ids = new Set<string>();
	for (const file of files) {
		if (!LAYER.test(file)) continue;
		const body = read(file);
		if (!object(body) || !Array.isArray(body.origins)) continue;
		for (const entry of body.origins) for (const id of members(entry)) ids.add(id);
	}
	return ids;
}

/** Keep the layer documents intact, including conditional members and addon fields. */
export function readLayers(
	draft: OriginDraft, files: string[], read: (key: string) => unknown,
	warnings: string[], template: boolean
): void {
	const originId = draft.namespace + ':' + draft.path;
	const layers: ImportedLayer[] = [];
	for (const file of files) {
		const match = file.match(LAYER);
		if (!match) continue;
		const body = read(file);
		if (!object(body) || !Array.isArray(body.origins) || !body.origins.some((v) => members(v).includes(originId))) continue;
		if (!validLayerFile(file)) throw new Error('Invalid layer file path ' + file);
		const [, namespace, directory, path] = match;
		if (!layers.length) {
			const builtIn = path === 'class' || path === 'origin';
			const folded = builtIn && directory !== 'origins/layer_additions' && body.standalone !== true;
			draft.layerId = (folded ? 'neoorigins' : namespace) + ':' + path;
		}
		layers.push({ file, originId, body });
	}
	if (!layers.length) {
		warnings.push('No layer-extension file found for this origin. Using neoorigins:origin.');
		return;
	}
	if (template) return; // generated membership, no source file to retain
	const [first] = layers;
	const plain = layers.length === 1 &&
		(draft.layerId === 'neoorigins:origin' || draft.layerId === 'neoorigins:class') &&
		first.file === 'data/' + draft.namespace + '/origins/origin_layers/' + draft.layerId.split(':')[1] + '.json' &&
		first.body.replace === false && Object.keys(first.body).length === 2 &&
		Array.isArray(first.body.origins) && first.body.origins.length === 1 && first.body.origins[0] === originId;
	if (!plain) draft.importedLayers = layers;
}

function rename(layer: ImportedLayer, id: string): Body {
	if (layer.originId === id) return layer.body;
	const update = (v: unknown) => v === layer.originId ? id : v;
	const body = { ...layer.body };
	if (Array.isArray(body.origins)) body.origins = body.origins.map((entry) => {
		if (!object(entry)) return update(entry);
		const row = { ...entry };
		if ('origin' in row) row.origin = update(row.origin);
		if (Array.isArray(row.origins)) row.origins = row.origins.map(update);
		return row;
	});
	if ('default_origin' in body) body.default_origin = update(body.default_origin);
	if (Array.isArray(body.exclude_random)) body.exclude_random = body.exclude_random.map(update);
	return body;
}

export function layerFiles(draft: OriginDraft): LayerFile[] {
	const id = draft.namespace + ':' + draft.path;
	if (draft.importedLayers?.length) {
		return draft.importedLayers.map((layer) => ({ path: layer.file, json: rename(layer, id) }));
	}
	const [ns, path] = draft.layerId.includes(':') ? draft.layerId.split(':', 2) : ['neoorigins', draft.layerId];
	const builtIn = path === 'origin' || path === 'class';
	const namespace = builtIn && ns === 'neoorigins' ? draft.namespace : ns;
	return [{
		path: 'data/' + namespace + '/origins/origin_layers/' + path + '.json',
		json: { replace: false, ...(builtIn && ns !== 'neoorigins' && { standalone: true }), origins: [id] }
	}];
}
