// Local preview of exported files only; never falls back to an SPA shell.
import { createServer } from "node:http";
import { readFile, stat } from "node:fs/promises";
import { extname, resolve, sep } from "node:path";

// Preview the path used by the build, regardless of the current SITE_URL.
const { basePath } = JSON.parse(
  await readFile(new URL("../.next/routes-manifest.json", import.meta.url), "utf8"),
);

const root = resolve("out");
const notFoundPage = await readFile(resolve(root, "404.html"));
const host = process.env.TV_WEBSITE_PREVIEW_HOST || "127.0.0.1";
const types = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css",
  ".js": "text/javascript",
  ".json": "application/json",
  ".txt": "text/plain; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".woff2": "font/woff2",
};

function sendNotFound(request, response) {
  response.writeHead(404, {
    "Content-Type": types[".html"],
    "Cache-Control": "no-store",
  }).end(request.method === "HEAD" ? undefined : notFoundPage);
}

const server = createServer(async (request, response) => {
  try {
    const url = new URL(request.url, "http://localhost");
    if (basePath && url.pathname === basePath) {
      response.writeHead(301, { Location: basePath + "/" + url.search }).end();
      return;
    }
    if (!url.pathname.startsWith(basePath + "/")) {
      sendNotFound(request, response);
      return;
    }
    let file = resolve(
      root,
      "." + decodeURIComponent(url.pathname.slice(basePath.length)),
    );
    if (file !== root && !file.startsWith(root + sep)) {
      response.writeHead(403).end("Forbidden");
      return;
    }
    if ((await stat(file)).isDirectory()) {
      if (!url.pathname.endsWith("/")) {
        response
          .writeHead(301, { Location: url.pathname + "/" + url.search })
          .end();
        return;
      }
      file = resolve(file, "index.html");
    }
    const body = await readFile(file);
    response.writeHead(200, {
      "Content-Type": types[extname(file)] || "application/octet-stream",
      "Cache-Control": "no-store",
    });
    response.end(request.method === "HEAD" ? undefined : body);
  } catch (error) {
    if (error.code === "ENOENT" || error.code === "ENOTDIR") {
      sendNotFound(request, response);
    } else {
      response.writeHead(500).end("Unable to serve file");
    }
  }
});

server.listen(3000, host, () => {
  const { address, family, port } = server.address();
  const hostname = family === "IPv6" ? `[${address}]` : address;
  console.log(`Static preview: http://${hostname}:${port}${basePath}/`);
});
