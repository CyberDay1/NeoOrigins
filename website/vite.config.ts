import { cpSync } from 'node:fs';
import { sveltekit } from '@sveltejs/kit/vite';
import { defineConfig } from 'vite';

// Blockly loads controls, cursors and sounds by filename at runtime. Serve
// the installed version's media with the site instead of using the demo CDN.
cpSync('node_modules/blockly/media', 'static/blockly-media', { recursive: true });

export default defineConfig({
	plugins: [sveltekit()]
});
