/// <reference types="vitest/config" />
import { defineConfig } from "vite";
import { svelte, vitePreprocess } from "@sveltejs/vite-plugin-svelte";
import tailwindcss from "@tailwindcss/vite";

export default defineConfig({
  plugins: [tailwindcss(), svelte({ preprocess: vitePreprocess() })],
  clearScreen: false,
  server: {
    port: 1420,
    strictPort: true,
    watch: { ignored: ["**/src-tauri/**"] },
  },
  build: {
    target: "es2022",
    outDir: "dist",
    // Приложение грузится с диска окна Tauri. Самый крупный чанк — 3D-движок (three.js + skinview3d),
    // неделимый модуль ~650 КБ, который подгружается лениво; остальной код укладывается в 500 КБ.
    chunkSizeWarningLimit: 720,
  },
  test: {
    include: ["src/**/*.test.ts"],
  },
});
