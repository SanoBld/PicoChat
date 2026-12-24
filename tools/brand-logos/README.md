# Logos of the AIs and services

`svg/` holds the original files. `make.py` turns them into `BrandPaths.kt`, which the app draws from.

- Most files come from [Lobe Icons](https://github.com/lobehub/lobe-icons) 1.107.0 (MIT), in their colour version when there is one.
- `duckduckgo` and `mojeek` come from [Simple Icons](https://github.com/simple-icons/simple-icons) 16.41.0 (CC0), with the colour given there.
- Changed by hand: `meta` is the one-colour outline in Meta's blue (the original has thirteen gradients), and `bing` uses one
  straight gradient, because radial ones cannot be drawn the same way in the app.

`name-mono.svg` is used instead of `name.svg` when the logo is drawn in a single colour and its layers cover each other.
A file may only hold `path`, `circle` and `ellipse`, filled with a plain colour, `currentColor` or a straight gradient.

To add a logo, put its file in `svg/`, then:

```
pip install svgpathtools
python3 tools/brand-logos/make.py
```

The logos are trademarks of their owners. They only show which AI or service is meant.
