# Segurança

Achou uma falha de segurança na Gota ou nas Mãos da Gota? **Não abra uma Issue pública.**

Use o aviso privado do GitHub: aba **Security › Report a vulnerability** neste repositório
(ou [este link](../../security/advisories/new)). Só os mantenedores veem o relato.

Conte o que encontrou, como reproduzir e a versão da Gota (Configurações do Android › Apps › Gota).
Respondemos assim que possível e avisamos quando a correção for publicada.

## O que a Gota faz para proteger você

- Atualizações só são aceitas com a assinatura digital do projeto (ECDSA P-256) e conferência de SHA-256.
- O APK é assinado com a chave do projeto; as Mãos só aceitam comandos da Gota assinada com a mesma chave.
- As Mãos nunca leem campos de senha e pedem sua permissão antes de enviar, pagar, comprar, apagar ou mudar configurações.
- As Mãos ficam desligadas por padrão e se desligam sozinhas após 5 minutos sem uso, para não deixar a Acessibilidade ligada à toa (e não atrapalhar apps de banco).
- Com o celular bloqueado, a Gota não lê mensagens, agenda, contatos nem usa as Mãos.
- Logins e chaves de API ficam só no aparelho e nunca entram no backup nem no relatório de problemas.
