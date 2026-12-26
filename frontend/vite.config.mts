import { fileURLToPath } from "node:url";
import tailwindcss from "@tailwindcss/vite";
import { defineConfig } from "vite";

const at = (path: string) => fileURLToPath(new URL(path, import.meta.url));

// Interface de l'application de bureau : `npm run build:desktop` ecrit ../desktop/ui, que cargo integre dans l'executable.
export default defineConfig({
  root: at("./desktop"),
  publicDir: false,
  plugins: [tailwindcss()],
  define: { "process.env.NEXT_PUBLIC_DESKTOP": JSON.stringify("1") },
  resolve: { alias: { "next/link": at("./desktop/next-shim.tsx"), "next/navigation": at("./desktop/next-shim.tsx"), "@": at(".") } },
  build: {
    outDir: at("../desktop/ui"),
    emptyOutDir: true,
    rollupOptions: { output: { entryFileNames: "app.js", assetFileNames: "app[extname]" } },
  },
});
