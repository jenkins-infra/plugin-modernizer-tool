{
  description = "Plugin Modernizer Tool";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-26.05";

  outputs = { nixpkgs, ... }:
    let
      systems = [
        "aarch64-darwin"
        "aarch64-linux"
        "x86_64-linux"
      ];
      forAllSystems = nixpkgs.lib.genAttrs systems;
      version = "3472.v74b_43525191b_";
      package = system:
        let
          pkgs = import nixpkgs { inherit system; };
          platform = if pkgs.stdenv.hostPlatform.isDarwin then "osx-aarch_64" else if pkgs.stdenv.hostPlatform.isAarch64 then "linux-aarch_64" else "linux-x86_64";
          src = pkgs.fetchurl {
            url = "https://github.com/jenkins-infra/plugin-modernizer-tool/releases/download/${version}/jenkins-plugin-modernizer-${version}-${platform}";
            hash = if pkgs.stdenv.hostPlatform.isDarwin
              then "sha256:aafed102eda7c8a0ea5996a417205b0d0a26e22485cbb0ff3d0c314f364cdd27"
              else if pkgs.stdenv.hostPlatform.isAarch64
              then "sha256:8d241ed1a355229c6d76027f4ee158660741bffea8b89709b95ee2fb1ba05eff"
              else "sha256:29bd95c20b22d8c40a3b140682d94bfeb1c55c3cdb789d741be56358b2abf945";
          };
        in
        pkgs.stdenvNoCC.mkDerivation {
          pname = "plugin-modernizer";
          inherit version src;
          dontUnpack = true;
          installPhase = ''
            install -Dm755 "$src" "$out/bin/plugin-modernizer"
          '';
          meta = {
            description = "CLI tool for modernizing Jenkins plugins";
            homepage = "https://github.com/jenkins-infra/plugin-modernizer-tool";
            license = pkgs.lib.licenses.mit;
            mainProgram = "plugin-modernizer";
            platforms = systems;
          };
        };
    in
    {
      packages = forAllSystems (system: {
        default = package system;
        plugin-modernizer = package system;
      });
    };
}
