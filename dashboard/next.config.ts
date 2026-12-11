import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  output: "standalone",   // Docker 이미지용 (dashboard/Dockerfile)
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
};

export default nextConfig;
