/** Builds plain static files into out/, so any static host can serve the page. */
const nextConfig = {
  output: "export",
  // For GitHub Pages the site lives under /<repository>, set with BASE_PATH=/AppendDB.
  basePath: process.env.BASE_PATH || "",
};

export default nextConfig;
