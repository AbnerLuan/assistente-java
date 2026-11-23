// O texto de cada código de erro gravado nos pedidos ao endpoint (agendador e endpoint.py); um
// código desconhecido aparece como veio.
export const ROTULO_ERRO_PEDIDO: Record<string, string> = {
  conexao: 'Sem conexão com o endpoint',
  timeout: 'Sem resposta no prazo',
  http_4xx: 'Pedido recusado (HTTP 4xx)',
  http_5xx: 'Erro no servidor da empresa (HTTP 5xx)',
  http_inesperado: 'Status HTTP fora do contrato',
  json_invalido: 'Resposta que não é JSON',
  pedido_id_diferente: 'pedido_id diferente do enviado',
  fora_do_contrato: 'Resposta fora do contrato',
  resposta_grande: 'Resposta grande demais',
  interno: 'Falha interna do atendimento',
  interrompido: 'Interrompido (o servidor reiniciou)',
  // Spec 28, só no modo gateway
  auth_4xx: 'Login no gateway recusado (HTTP 4xx)',
  auth_5xx: 'Erro no login do gateway (HTTP 5xx)',
  auth_conexao: 'Sem conexão para o login no gateway',
  auth_timeout: 'Login no gateway sem resposta no prazo',
  auth_fora_do_contrato: 'Login no gateway fora do contrato',
  cifra_invalida: 'Recibo que não decifra com a chave',
  recibo_invalido: 'Recibo fora do contrato',
  sem_retorno: 'Retorno da IA não chegou no prazo',
  falha_ia: 'A IA da empresa falhou (FALHA_IA)',
  sem_numero_colaborador: 'Celular sem telefone gravado',
  sem_numero_comandos: 'Pedido de tarefa sem o número de comandos',
};

// Por que a resposta pronta da IA não foi enviada (descartada).
export const ROTULO_DESCARTE_RESPOSTA: Record<string, string> = {
  humano_assumiu: 'o colaborador respondeu antes',
  cliente_mandou_mais: 'o cliente mandou outra mensagem antes',
  estado_mudou: 'a conversa saiu da IA antes',
  modo_mudou: 'o modo do número mudou antes',
  erro_envio: 'falha no envio pelo WhatsApp',
  interrompido: 'o sistema reiniciou antes do envio',
  interrompido_no_envio: 'o sistema reiniciou no meio do envio (não é refeito)',
  limite_hora: 'limite de respostas por hora do número',
  numero_inativo: 'o número foi desativado ou desconectou',
};

// hasOwn: o código vem do servidor e não pode casar com constructor, __proto__ etc. do protótipo;
// código fora do mapa aparece como veio.
export function rotuloDoCodigo(mapa: Record<string, string>, codigo: string): string {
  return Object.hasOwn(mapa, codigo) ? mapa[codigo] : codigo;
}
