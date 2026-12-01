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
- Integrações: os logins dos serviços ficam só no aparelho (arquivo com permissão 600) e as gotas não falam direto com o serviço:
  passam pelo cérebro da Gota, que põe o login e aplica a permissão de cada gota (Não usa / Só lê / Lê e age). No modo
  "Só lê", ferramentas que alteram dados nem aparecem para a IA e as chamadas a elas são recusadas. Integrações "de terceiro"
  são sinalizadas no app porque não são publicadas pela empresa do serviço.
- Conta Gota: o pacote de sincronização é cifrado no aparelho (AES-256-GCM) e a rede de gotas usa cifra de ponta a ponta
  derivada da frase de segurança (PBKDF2-HMAC-SHA256, 200 mil iterações, com autenticação HMAC). A frase nunca sai do
  aparelho; o servidor guarda só blobs cifrados, a senha como hash scrypt e limita tentativas de login e de recuperação.
- ⏹ Parar encerra o processo da IA e todos os filhos dele (o grupo de processos inteiro), não só a resposta na tela.
