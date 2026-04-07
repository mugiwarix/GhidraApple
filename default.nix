{
  lib,
  ghidra,
  gradle,
  src ? ./.,
  version ? "unstable",
}:

ghidra.buildGhidraExtension (finalAttrs: {
  pname = "GhidraApple";
  inherit src version;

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
