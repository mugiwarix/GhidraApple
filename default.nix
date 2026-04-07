{
  lib,
  ghidra,
  gradle,
  src ? lib.cleanSource ./.,
  version ? null,
}:

let
  packageVersion =
    if version != null then
      version
    else if builtins.isAttrs src && src ? lastModifiedDate && src ? shortRev then
      "unstable-${src.lastModifiedDate}-${src.shortRev}"
    else if builtins.isAttrs src && src ? lastModifiedDate then
      "unstable-${src.lastModifiedDate}"
    else
      "unstable";
in
ghidra.buildGhidraExtension (finalAttrs: {
  pname = "GhidraApple";
  inherit src;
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
