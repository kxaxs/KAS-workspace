import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig(({ mode }) => ({
  plugins: [react()],
  server: {
    port: 5174,
    host: true,
  },
  build: {
    outDir: mode === "pwa" ? "build-pwa" : "build",
  },
  define: {
    __IS_PWA__: mode === "pwa",
  },
}));
