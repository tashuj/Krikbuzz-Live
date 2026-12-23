import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Dev: proxy API + WebSocket to the Spring Boot backend. Prod: the Docker image serves this build from Spring.
const API = process.env.API_TARGET || 'http://localhost:8080'; // override to point the dev/preview proxy elsewhere

export default defineConfig({
  plugins: [react()],
  preview: { proxy: { '/api': API, '/ws': { target: API.replace(/^http/, 'ws'), ws: true } } },
  server: {
    proxy: {
      '/api': API,
      '/ws': { target: API.replace(/^http/, 'ws'), ws: true },
    },
  },
});
