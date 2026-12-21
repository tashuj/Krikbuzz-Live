import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Dev: proxy API + WebSocket to the Spring Boot backend. Prod: the Docker image serves this build from Spring.
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api': 'http://localhost:8080',
      '/ws': { target: 'ws://localhost:8080', ws: true },
    },
  },
});
