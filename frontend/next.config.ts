import type { NextConfig } from "next";

// L'API Spring Boot (sans CORS) est appelee via ce proxy : le navigateur ne parle qu'a Next.js.
const API_URL = process.env.API_URL ?? "http://localhost:8080";

const nextConfig: NextConfig = {
  // la prospection relit des sites tiers : le proxy /api doit patienter plus que les 30 s par defaut
  experimental: { proxyTimeout: 180_000 },
  cacheComponents: true,
  partialPrefetching: true,
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
  async rewrites() {
    return [
      { source: "/api/:path*", destination: `${API_URL}/api/:path*` },
      // Swagger UI du backend, accessible depuis la meme origine
      { source: "/swagger-ui.html", destination: `${API_URL}/swagger-ui.html` },
      { source: "/swagger-ui/:path*", destination: `${API_URL}/swagger-ui/:path*` },
      { source: "/v3/api-docs/:path*", destination: `${API_URL}/v3/api-docs/:path*` },
      { source: "/v3/api-docs", destination: `${API_URL}/v3/api-docs` },
    ];
  },
};

export default nextConfig;
