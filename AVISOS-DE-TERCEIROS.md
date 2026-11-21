# Componentes de terceiros

O APK inclui estes binários (arm64), compilados pelo projeto [Termux](https://github.com/termux/termux-packages):

| Arquivo | Projeto | Versão | Licença | Código-fonte |
|---|---|---|---|---|
| `libproot.so`, `libproot-loader.so` | PRoot (fork do Termux) | 5.1.107.102 | GPL-2.0 | https://github.com/termux/proot |
| `libtalloc.so` | talloc (Samba) | 2.5.0 | LGPL-3.0 | https://talloc.samba.org |
| `libandroid-shmem.so` | libandroid-shmem | 0.7 | BSD-3-Clause | https://github.com/termux/libandroid-shmem |

Baixados durante a instalação, direto das fontes oficiais (não fazem parte do APK):
- Ubuntu 24.04 (imagem oficial `library/ubuntu` do Docker Hub) e pacotes do Ubuntu (licenças de cada pacote).
- [Claude Code](https://claude.com/claude-code), da Anthropic, pelo instalador oficial, sujeito aos termos da Anthropic.
- [Codex CLI](https://github.com/openai/codex), da OpenAI (Apache-2.0).
