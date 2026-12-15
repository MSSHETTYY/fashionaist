# FashionAIst frontend

React + TypeScript (Vite) app for FashionAIst. See the [root README](../README.md) for the whole project.

```bash
npm install
npm run dev     # http://localhost:5173, proxies /api to the backend on :8080
npm test        # renderer snapshot tests: every garment x silhouette x neckline x sleeve x length
npm run build   # production build into dist/ (served by nginx in Docker)
```

| Folder | What it holds |
|---|---|
| `src/design/` | Design Playground: parametric SVG renderer, tabbed controls, prompt bar |
| `src/design3d/` | 3D studio and runway (three.js): body measuring, fitted garment, procedural animation |
| `public/catalogue/` | Product photos (credits in `CREDITS.md`) |
| `public/fabrics/` | Fabric light maps, overlay-blended onto any colour |
| `public/avatar/` | The rigged 3D model, built by `tools/avatar/build_avatar.py` |
