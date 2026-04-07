# flake.nix
{
  description = "GhidraApple Ghidra extension";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs =
    { self, nixpkgs }:
    let
      systems = [
        "x86_64-linux"
        "aarch64-linux"
        "x86_64-darwin"
        "aarch64-darwin"
      ];
      forAllSystems = nixpkgs.lib.genAttrs systems;
    in
    {
      packages = forAllSystems (
        system:
        let
          pkgs = import nixpkgs { inherit system; };

          version =
            if self ? shortRev && self ? lastModifiedDate then
              "unstable-${self.lastModifiedDate}-${self.shortRev}"
            else if self ? shortRev then
              "unstable-${self.shortRev}"
            else
              "unstable";
        in
        {
          default = (pkgs.callPackage ./default.nix { }).overrideAttrs (_: {
            inherit version;
          });
        }
      );
    };
}
