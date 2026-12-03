import { build } from 'esbuild';
import { copyFile, mkdir, readFile } from 'node:fs/promises';
import { resolve } from 'node:path';

const source = process.env.GAIA_VIEWER_FRAMEWORK ?? '/app/apps/frontend/src';
const entry = process.env.GAIA_VIEWER_INPUT ?? '/viewer';
const out = process.env.GAIA_VIEWER_OUTPUT ?? '/output';

await mkdir(out, { recursive: true });
await build({
  entryPoints: { viewer: resolve(entry, 'viewer.tsx') },
  nodePaths: ['/app/node_modules'],
  bundle: true,
  define: { 'process.env.NODE_ENV': '"production"' },
  format: 'iife',
  jsx: 'automatic',
  target: 'chrome120',
  legalComments: 'linked',
  outdir: out,
  minify: true,
  plugins: [{
    name: 'workspace-desktop-entry',
    setup(plugin) {
      plugin.onResolve({ filter: /^\.\/workspace-desktop$/ }, () => ({
        path: resolve(source, 'pages/Computers/components/WorkspaceDesktop.tsx'),
      }));
      plugin.onResolve({ filter: /utils\/websocketUtils$/ }, () => ({ path: 'native', namespace: 'desktop-socket' }));
      plugin.onLoad({ filter: /.*/, namespace: 'desktop-socket' }, () => ({
        contents: 'export const getWebSocketRouteUrl = () => "wss://gaia-desktop.invalid/session";',
      }));
      plugin.onLoad({ filter: /[\\/]playDesktopVideo\.ts$/ }, async ({ path }) => {
        if (path !== resolve(source, 'hooks/computers/video/playDesktopVideo.ts')) return;

        // Android WebView can report VP8 as supported while its default decoder rejects live frames.
        const contents = await readFile(path, 'utf8');
        const vp8 = "codec: 'vp8', codedWidth: 1280, codedHeight: 800, optimizeForLatency: true";
        if (contents.split(vp8).length !== 2) throw new Error('Review the Android VP8 configuration against the updated Framework decoder');

        return {
          contents: contents.replace(vp8, vp8 + ", hardwareAcceleration: 'prefer-software'"),
          loader: 'ts',
        };
      });
    },
  }],
});

for (const name of ['index.html', 'theme.css']) {
  await copyFile(resolve(entry, name), resolve(out, name));
}
