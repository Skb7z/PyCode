import { build } from "esbuild";
await build({
  entryPoints: ["src/editor.js"],
  bundle: true,
  minify: true,
  format: "iife",
  target: ["chrome80"],
  legalComments: "none",
  outfile: "../app/src/main/assets/editor/bundle.js",
});
console.log("editor bundle built");
