{
  lib,
  ghidra,
  gradle,
}:

ghidra.buildGhidraExtension (finalAttrs: {
  pname = "GhidraApple";
  version = "unstable";
  src = ./.;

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
