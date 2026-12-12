import { build } from "esbuild";
import { transformAsync } from "@babel/core";
import linker from "@angular/compiler-cli/linker/babel";
import { needsLinking } from "@angular/compiler-cli/linker";
import { mkdir, copyFile, readFile } from "node:fs/promises";

const dest = "../backend/src/main/resources/static";
await mkdir(dest, { recursive: true });
const angularLinker = {
  name: "angular-linker",
  setup(builder) {
    builder.onLoad({ filter: /\.mjs$/ }, async ({ path }) => {
      const contents = await readFile(path, "utf8");
      if (!needsLinking(path, contents)) return;
      const linked = await transformAsync(contents, {
        filename: path,
        plugins: [linker],
        babelrc: false,
        configFile: false,
        compact: false,
      });
      return { contents: linked.code, loader: "js" };
    });
  },
};
await build({
  entryPoints: ["out/main.js"],
  bundle: true,
  minify: true,
  format: "esm",
  outfile: dest + "/app.js",
  plugins: [angularLinker],
  legalComments: "eof",
  define: { ngDevMode: "false" },
});
for (const file of ["index.html", "styles.css"])
  await copyFile("src/" + file, dest + "/" + file);
