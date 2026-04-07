{
  lib,
  ghidra,
  gradle,
  src ? ./.,
  version ? null,
}:

let
  srcPath = if builtins.isAttrs src && src ? outPath then src.outPath else src;
  cleanSrc = lib.cleanSourceWith {
    src = srcPath;
    filter = path: type:
      let
        pathStr = toString path;
        srcStr = toString srcPath;
        relativePath = lib.removePrefix "${srcStr}/" pathStr;
        topLevelName = builtins.head (lib.splitString "/" relativePath);
      in
      pathStr == srcStr || (
        lib.cleanSourceFilter path type
        && !(builtins.elem topLevelName [
          ".direnv"
          ".git"
          "build"
          "dist"
          "result"
        ])
      );
  };
  packageVersion =
    if version != null then
      version
    else if builtins.isAttrs src && src ? shortRev && src ? lastModifiedDate then
      "unstable-${src.lastModifiedDate}-${src.shortRev}"
    else if builtins.isAttrs src && src ? shortRev then
      "unstable-${src.shortRev}"
    else
      "unstable";
in
ghidra.buildGhidraExtension (finalAttrs: {
  pname = "GhidraApple";
  src = cleanSrc;
  version = packageVersion;

  mitmCache = gradle.fetchDeps {
    pkg = finalAttrs.finalPackage;
    data = ./deps.json;
  };

  meta = {
    description = "Better Apple binary analysis for Ghidra";
    homepage = "https://github.com/mugiwarix/GhidraApple";
    license = lib.licenses.gpl3Only;
  };
})
