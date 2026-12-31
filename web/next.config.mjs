/** static export into out/ */
const nextConfig = {
  output: "export",
  // set BASE_PATH=/AppendDB for github pages
  basePath: process.env.BASE_PATH || "",
};

export default nextConfig;
