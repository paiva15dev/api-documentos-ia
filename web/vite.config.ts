import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

// Em desenvolvimento, o Vite repassa /v1 para a API. Assim front e API ficam na mesma
// origem (localhost:5173): o cookie do refresh token funciona e não precisamos de CORS.
const proxy = {
  '/v1': { target: process.env.API_URL ?? `http://localhost:${process.env.API_HOST_PORT ?? 8080}`, changeOrigin: false },
};

export default defineConfig({
  plugins: [react()],
  server: { proxy },
  preview: { proxy },
  test: { environment: 'node' },
});
