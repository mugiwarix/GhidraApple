{
  description = "GhidraApple Ghidra extension";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs = { self, nixpkgs }:
    let
      systems = [
        "x86_64-linux"
        "aarch64-linux"
        "x86_64-darwin"
        "aarch64-darwin"
      ];
      forAllSystems = nixpkgs.lib.genAttrs systems;
    in {
      packages = forAllSystems (
        system:
        let
          pkgs = import nixpkgs { inherit system; };
          src = pkgs.lib.cleanSourceWith {
            src = ./.;
            filter = path: type:
              let
                pathStr = toString path;
                rootStr = toString ./.;
                relativePath = pkgs.lib.removePrefix "${rootStr}/" pathStr;
                topLevelName = builtins.head (pkgs.lib.splitString "/" relativePath);
              in
              pathStr == rootStr || (
                pkgs.lib.cleanSourceFilter path type
                && !(builtins.elem topLevelName [
                  ".direnv"
                  "build"
                  "dist"
                  "result"
                ])
              );
          };
          version =
            if self ? shortRev && self ? lastModifiedDate then
              "unstable-${self.lastModifiedDate}-${self.shortRev}"
            else if self ? shortRev then
              "unstable-${self.shortRev}"
            else
              "unstable";
        in {
          default = pkgs.callPackage ./default.nix {
            inherit src version;
          };
        }
      );
    };
}
