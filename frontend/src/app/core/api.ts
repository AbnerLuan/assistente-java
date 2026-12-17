// Tipos do contrato da API do painel (/api). Datas chegam como string ISO.

export interface LoginResposta {
  token: string;
  expira_em: string;
}

// LIMITE_NOME_AGENTE do backend (rotas.py): vale para nome de agente e de serviço.
export const LIMITE_NOME = 100;

export type EstadoEvolution = 'open' | 'connecting' | 'close' | 'indisponivel';

// Perfil da instalação (perfil.py). O menu Atendimento só aparece no ATENDIMENTO.
export type PerfilInstalacao = 'PESSOAL' | 'ATENDIMENTO';

export interface Status {
  // null no ATENDIMENTO (35b): o estado de cada número está em Números
  evolution: { estado: EstadoEvolution | null };
  conversas: { total: number; autorizadas: number; pendentes: number };
  ultima_mensagem_em: string | null;
  // Opcional: ausente conta como PESSOAL.
  perfil?: PerfilInstalacao;
  // Spec 09: true quando a passagem para o outro painel está ligada (mostra o seletor de perfil).
  outro_painel?: boolean;
  // Spec 33: números ativos e quantos estão conectados (status salvo). Ausente em backend anterior.
  // desativados (spec X, lote 4, X14): só no ATENDIMENTO; os cadastrados fora de ativos e conectados. Ausente em backend anterior.
  numeros?: { conectados: number; ativos: number; desativados?: number };
  // Spec U3: só no ATENDIMENTO; as chaves que o menu da equipe precisa saber (suporte ligado = a lista de Clientes existe). Ausente em backend anterior.
  recursos?: { suporte: boolean };
}

// POST /api/auth/passe: a URL do outro painel, já com o passe de 60 s no fragmento.
export interface PasseResposta {
  url: string;
}

export interface Opcoes {
  modelos: { id: string; nome: string }[];
  ferramentas: string[];
  tipos_destino: string[];
}

export interface Agente {
  id: number;
  nome: string;
  system_prompt: string;
  modelo: string;
  ferramentas: string[];
  ativo: boolean;
  criado_em: string;
  atualizado_em: string;
}

export type AgenteEntrada = Pick<
  Agente,
  'nome' | 'system_prompt' | 'modelo' | 'ferramentas' | 'ativo'
>;

export interface Servico {
  id: number;
  nome: string;
  webhook_url: string;
  headers: Record<string, string>;
  ativo: boolean;
  // Spec 41: libera endereço da rede interna (só o administrador muda).
  permite_rede_interna?: boolean;
  criado_em: string;
}

export type ServicoEntrada = Pick<Servico, 'nome' | 'webhook_url' | 'headers' | 'ativo'> & {
  permite_rede_interna?: boolean;
};

export interface ResultadoTeste {
  ok: boolean;
  status: number | null;
  tempo_ms: number;
  corpo: string | null;
  erro: string | null;
}

export type TipoJid = 'individual' | 'grupo';

// Identificada por id (as rotas da API e do painel usam o id): o mesmo jid pode existir em dois
// números, como duas conversas diferentes.
export interface Conversa {
  id: number;
  numero_id: number;
  numero_apelido: string | null;
  jid: string;
  apelido: string | null;
  tipo_jid: TipoJid;
  destino_tipo: string | null;
  destino_id: number | null;
  destino_nome: string | null;
  autorizada: boolean;
  responder_sempre: boolean;
  criada_em: string;
  ultima_mensagem_em: string | null;
  // US$ por dia; null = ilimitado. Opcional: ausente conta como ilimitado.
  limite_diario_usd?: number | null;
  // Só no detalhe (GET/PUT /api/conversas/{id}): gasto de hoje e do mês, em US$.
  custo_hoje?: number;
  custo_mes?: number;
}

export interface ConversaNova {
  jid: string;
  // Ausente: o número principal.
  numero_id?: number;
  apelido?: string | null;
  destino_tipo: string;
  destino_id: number;
  autorizada?: boolean;
  responder_sempre?: boolean;
}

export interface ConversaAlteracao {
  apelido?: string | null;
  autorizada?: boolean;
  responder_sempre?: boolean;
  limite_diario_usd?: number | null;
}

// midia: vídeo, documento, figurinha... (só o atendimento grava).
export type TipoMensagem = 'texto' | 'audio' | 'imagem' | 'midia';

// user: o contato (cliente, no atendimento); assistant: a IA; atendente: quem escreveu no próprio
// celular do número (só no atendimento).
export type PapelMensagem = 'user' | 'assistant' | 'atendente';

export interface Mensagem {
  id: number;
  jid: string;
  papel: PapelMensagem;
  autor_jid: string | null;
  autor_nome: string | null;
  // Como está no histórico que o Claude vê: carimbo, cabeçalho de grupo, marcador e recuo.
  conteudo: string;
  // null: histórico importado sem horário (a hora original se perdeu na migração).
  criado_em: string | null;
  // O conteúdo pronto para exibir (agentes.para_exibicao no backend). Opcionais: a tela cai no
  // conteudo cru se vierem ausentes.
  tipo?: TipoMensagem;
  autor?: string | null;
  texto?: string;
}

export interface PaginaMensagens {
  mensagens: Mensagem[];
  proximo: number | null;
}

export interface Fato {
  id: number;
  jid: string;
  texto: string;
  origem: 'auto' | 'manual';
  criado_em: string;
}

// jid e conversa_id só vêm do backend (a tela não precisa deles para mostrar).
export interface Perfil {
  conversa_id?: number;
  jid?: string;
  conteudo_md: string;
  atualizado_em: string | null;
}

// Resumo das mensagens que já saíram da janela do Claude ("" quando não há).
export interface Resumo {
  jid?: string;
  resumo: string;
  atualizado_em: string | null;
}

// LIMITE_RESUMO do backend (rotas.py).
export const LIMITE_RESUMO = 8000;

// Valores em US$, sem arredondar; dia no formato AAAA-MM-DD (hora local do servidor).
export interface CustoDoDia {
  dia: string;
  custo: number;
}

export interface CustoPorConversa {
  // Conversa apagada: o histórico de custo continua, com conversa_id e apelido null.
  conversa_id: number | null;
  jid: string;
  apelido: string | null;
  apagada: boolean;
  hoje: number;
  mes: number;
  periodo: number;
  limite_diario_usd: number | null;
}

export interface CustoPorAgente {
  agente_id: number | null;
  nome: string | null;
  periodo: number;
}

export interface CustoPorModelo {
  modelo: string;
  periodo: number;
  tokens_entrada: number;
  tokens_saida: number;
  tokens_cache_lido: number;
  tokens_cache_gravado: number;
  buscas_web: number;
}

export interface Custos {
  hoje: number;
  ultimos_7_dias: number;
  mes_atual: number;
  periodo: { de: string; ate: string; total: number };
  por_dia: CustoDoDia[];
  por_conversa: CustoPorConversa[];
  por_agente: CustoPorAgente[];
  por_modelo: CustoPorModelo[];
}

// --- Números (instâncias da Evolution) ---

// PADRAO_INSTANCIA do backend (numeros.py).
export const PADRAO_INSTANCIA = /^[a-z0-9_-]{1,40}$/;

// A sessão encerrada (spec 35) chega como status 'desconectado' com motivo 'sessao_encerrada': a coluna do
// banco não aceita um status novo sem migração.
export type StatusNumero = 'desconhecido' | 'conectado' | 'conectando' | 'desconectado';

// Spec 35: por que o número está fora do ar (null = sem motivo conhecido ou conectado).
export type MotivoNumero = 'sessao_encerrada' | 'reconectando' | 'conflito';

export interface Numero {
  id: number;
  instancia: string;
  apelido: string;
  telefone: string | null;
  status: StatusNumero;
  // Desde quando está no status atual (hora local do servidor); null antes da primeira consulta.
  status_em: string | null;
  principal: boolean;
  ativo: boolean;
  destino_padrao: { tipo: string; id: number | null; modulo: string | null } | null;
  conversas: number;
  // Spec 35 (ausentes em respostas antigas: tratar como null).
  motivo?: MotivoNumero | null;
  // ISO da próxima reconexão automática (motivo 'reconectando').
  proxima_tentativa?: string | null;
  // Celular conectado também em outra instância ("Este celular também está conectado na instância X").
  aviso?: string | null;
  // U5 lote 2 (U5): o estado que a pessoa vê, calculado no servidor. `conectando` só enquanto o QR está em leitura.
  // Ausente em respostas antigas: a tela cai no `status` (ver conexaoDoNumero).
  conexao?: ConexaoDoNumero;
}

export type ConexaoDoNumero = 'conectado' | 'conectando' | 'desconectado';

export interface NumeroNovo {
  instancia: string;
  apelido: string;
}

// O QR nunca é guardado: vem só na resposta e vale poucos segundos.
export interface QrCode {
  base64: string;
  expira_em: string;
}

export interface NumeroCriado {
  numero: Numero;
  qr: QrCode | null;
}

// GET /qr e POST /reconectar. desconectado = o prazo do pareamento acabou sem conectar.
export interface RespostaQr {
  status: StatusNumero;
  qr: QrCode | null;
}

export interface SituacaoNumero {
  status: StatusNumero;
  telefone: string | null;
  status_em: string | null;
}

// --- Atendimento (só no perfil ATENDIMENTO; no PESSOAL as rotas dão 404) ---

export type EstadoAtendimento = 'ia' | 'humano' | 'silenciada';

export interface ConversaAtendimento {
  conversa_id: number;
  numero_id: number;
  numero_apelido: string;
  jid: string;
  // Apelido da conversa (o nome do cliente); null até ele escrever.
  nome: string | null;
  estado: EstadoAtendimento;
  ultimo_cliente_em: string | null;
  ultimo_humano_em: string | null;
  ultima_mensagem_em: string | null;
  // Spec 39: preenchido quando o cliente espera um colaborador (estado humano); ausente num backend anterior.
  aguardando_humano_desde?: string | null;
  bloqueado: boolean;
  // Spec G (G3): o contato está na lista "a IA não responde" deste número; ausente num backend anterior.
  ia_desligada?: boolean;
  // Trecho de até 120 caracteres; null sem mensagens.
  ultima_mensagem: string | null;
  // U5 lote 6 (U17): há mensagem do contato depois da última leitura DA PESSOA que fez o pedido; a equipe (e o "ver como") recebe sempre falso. Ausente num backend anterior.
  nao_lida?: boolean;
}

// Spec G (G3): um contato que a IA não responde. contato = só dígitos com DDI (ou "<id>@lid"); apelido pode vir da conversa.
export interface ContatoIgnorado {
  numero_id: number;
  contato: string;
  apelido: string | null;
  criado_em: string;
}

// Spec M: a memória do contato de uma conversa (fatos, nome preferido, sobre a pessoa e resumo) e a opção "Lembrar dos contatos" do número.
export interface FatoDaMemoria {
  id: number;
  texto: string;
  origem: 'auto' | 'manual';
  criado_em: string;
  atualizado_em: string;
}

export interface MemoriaDoContato {
  chave_ativa: boolean;
  lembrar: boolean;
  nome_preferido: string | null;
  sobre: string;
  resumo: string;
  atualizado_em: string | null;
  fatos: FatoDaMemoria[];
}

export interface MemoriaDoNumero {
  numero_id: number;
  chave_ativa: boolean;
  lembrar: boolean;
}

export interface MensagemAtendimento {
  id: number;
  // Spec 39: id da resposta da IA (PedidoReal.id) que gerou a mensagem. O servidor ainda não manda: sem ele, não há link.
  pedido_id?: number | null;
  papel: PapelMensagem;
  tipo: TipoMensagem;
  texto: string;
  autor_nome: string | null;
  criado_em: string | null;
  // Spec 25. Ausentes num backend anterior: sem botão de imagem e sem a tag "pelo painel".
  imagem?: boolean;
  origem_envio?: 'painel' | null;
}

// Spec 25: resposta do POST /api/atendimento/conversas/{id}/mensagens (201/200 enviado, 202 incerto).
export interface RespostaEnvioPainel {
  chave: string;
  estado: 'enviado' | 'incerto';
  mensagem: MensagemAtendimento | null;
}

// Spec 26: envio em massa (GET/POST /api/atendimento/envios*).
export type EstadoLote = 'em_andamento' | 'pausado' | 'cancelado' | 'concluido';
export type EstadoItemEnvio = 'pendente' | 'enviando' | 'enviado' | 'falhou' | 'incerto' | 'pulado' | 'cancelado';

export interface LoteEnvio {
  id: number;
  numero_id: number;
  numero_apelido: string | null;
  nome: string | null;
  estado: EstadoLote;
  // manual | numero_desconectado | falhas_seguidas
  pausa_motivo: string | null;
  proximo_envio_em: string | null;
  intervalo_min_s: number;
  intervalo_max_s: number;
  janela_inicio: string;
  janela_fim: string;
  falhas_seguidas: number;
  login: string;
  criado_em: string;
  encerrado_em: string | null;
  total: number;
  contagens: Partial<Record<EstadoItemEnvio, number>>;
}

export interface ItemEnvio {
  ordem: number;
  telefone: string;
  estado: EstadoItemEnvio;
  // Código fixo: sem_whatsapp | bloqueado | silenciada | tentativas | recusado | interrompido | cancelado | conversa_indisponivel
  motivo: string | null;
  tentativas: number;
  conversa_id: number | null;
  enviado_em: string | null;
}

export interface DetalheLoteEnvio extends LoteEnvio {
  texto: string;
  itens: ItemEnvio[];
  // A ordem do último item da página quando pode haver mais; null no fim.
  proxima_pagina: number | null;
}

export interface InvalidoEnvio {
  valor: string;
  motivo: string;
}

export interface PreviaEnvio {
  validos: string[];
  invalidos: InvalidoEnvio[];
  duplicados: string[];
  do_bot: string[];
  duracao_estimada_s: number;
}

export interface NovoEnvio {
  chave: string;
  numero_id: number;
  nome?: string | null;
  texto: string;
  numeros: string[];
  intervalo_min_s: number;
  intervalo_max_s: number;
  janela_inicio: string;
  janela_fim: string;
  aceite: true;
}

export interface EventoAtendimento {
  id: number;
  tipo: string;
  de: string | null;
  para: string | null;
  origem: string;
  dados: Record<string, unknown>;
  criado_em: string;
}

// Por que a resposta da IA não saiu (ou parou no meio), conferido logo antes de enviar.
export type DescarteResposta =
  | 'humano_assumiu'
  | 'cliente_mandou_mais'
  | 'estado_mudou'
  | 'modo_mudou'
  | 'erro_envio'
  | 'interrompido';

// Um pedido ao endpoint da empresa num modo real: o que ela decidiu e o que foi enviado ao cliente.
export interface PedidoReal {
  id: number;
  iniciado_em: string;
  concluido_em: string | null;
  // null quando o pedido falhou (erro preenchido) ou ainda está em aberto.
  acao: 'responder' | 'nao_responder' | 'transferir' | null;
  mensagens: string[];
  motivo: string | null;
  mensagem_cliente: string | null;
  erro: string | null;
  http_status: number | null;
  duracao_ms: number | null;
  enviadas: number;
  descartada_motivo: string | null;
  // Spec 12; ausente num backend anterior (era sempre o endpoint da empresa).
  provedor?: ProvedorAtendimento;
}

export interface DetalheAtendimento extends ConversaAtendimento {
  mensagens: MensagemAtendimento[];
  // Spec 31: há mensagens antes das devolvidas (use a rota de mensagens anteriores).
  mensagens_anteriores?: boolean;
  eventos: EventoAtendimento[];
  // Spec 06. Ausentes num backend anterior: sem pedidos reais e ninguém aguardando.
  pedidos?: PedidoReal[];
  motivo_transferencia?: string | null;
}

// Spec 31: uma página de mensagens anteriores, em ordem cronológica; proximo é o cursor (null = acabou).
export interface PaginaMensagensAtendimento {
  mensagens: MensagemAtendimento[];
  proximo: number | null;
}

export type ModoAtendimento =
  | 'desligado'
  | 'sombra'
  | 'ia_primeiro'
  | 'humano_primeiro'
  | 'so_fora_do_horario';

// Spec 12: quem decide a resposta, escolhido no servidor para a instalação inteira.
export type ProvedorAtendimento = 'empresa' | 'nuvem';

// Spec 27: o número de comandos recebe os pedidos de tarefa dos colaboradores (no máximo um).
export type PapelNumero = 'atendimento' | 'comandos';

export interface ConfigAtendimento {
  numero_id: number;
  modo: ModoAtendimento;
  agente_id: number | null;
  // US$ por dia de cada conversa nova; null = sem limite.
  limite_diario_usd: number | null;
  agrupamento_s: number;
  carencia_s: number;
  retorno_ia_min: number;
  horario_json: string;
  fuso: string;
  max_respostas_hora: number;
  max_turnos_ia: number;
  grupo_interno_jid: string | null;
  alerta_sem_resposta_min?: number;
  mensagem_transferencia: string;
  atualizado_em: string;
  // Só o booleano: a URL e a credencial do endpoint da empresa nunca chegam ao painel. Ausente
  // (backend anterior à spec 05) conta como não configurado. Desde a spec 12, sinônimo de
  // provedor_configurado.
  endpoint_configurado?: boolean;
  // Spec 12. Ausentes num backend anterior: provedor empresa, sem a configuração da IA na nuvem.
  provedor?: ProvedorAtendimento;
  provedor_configurado?: boolean;
  // IA na nuvem: instruções e base de conhecimento do número (null = vazias) e o modelo (null = o padrão).
  ia_instrucoes?: string | null;
  ia_base?: string | null;
  ia_modelo?: string | null;
  // Spec 27. Ausentes num backend anterior: papel atendimento, sem autorizados nem gateway.
  papel?: PapelNumero;
  // Telefones aceitos além dos celulares corporativos, só dígitos (normalizados no servidor).
  comandos_autorizados?: string[];
  gateway_ativo?: boolean;
  // Spec U14: falso onde instruções e base só se editam no Configurar a IA (painel do cliente ligado, cliente fora da instalação); ausente (servidor anterior) vale verdadeiro
  ia_editavel_aqui?: boolean;
}

// GET /api/atendimento/comandos (spec 27): qual é o número de comandos e se o gateway está ligado.
// Spec 32: o modo e o papel de cada número (GET /api/atendimento/modos).
export interface ModoDoNumero {
  numero_id: number;
  modo: ModoAtendimento;
  papel: PapelNumero;
  // Spec X lote 3 (DXL3.2): o término previsto do acompanhado (ISO local); nulo fora dele
  acompanhado_ate?: string | null;
}

// Spec 38: GET /api/atendimento/numeros/resumo, uma linha por número. O motivo é decidido no servidor
// (modulos/atendimento/modos.py, motivo_da_resposta); `desconectado` o painel acrescenta pela conexão.
export type MotivoIa =
  | 'inativo'
  | 'desconectado'
  | 'comandos'
  | 'desligado'
  | 'sombra'
  | 'sem_servicos'
  | 'sem_provedor'
  | 'limite'
  | 'limite_hora'
  | 'dentro_do_horario'
  | 'ia_primeiro'
  | 'humano_primeiro'
  | 'fora_do_horario'
  | 'fora_do_horario_sem_horario';

export interface ResumoDoNumero {
  numero_id: number;
  modo: ModoAtendimento;
  papel: PapelNumero;
  horario: 'dentro' | 'fora' | 'sem_horario';
  grupo_configurado: boolean;
  aguardando: number;
  sugestoes_sem_avaliacao: number;
  ia_responde: boolean;
  motivo: MotivoIa;
  // U5 lote 2 (U4): a frase da regra única do servidor; ausente em respostas antigas (a tela usa o texto do motivo).
  frase?: string;
}

export interface NumeroDeComandos {
  numero_id: number | null;
  gateway_ativo: boolean;
}

// GET /api/atendimento/numeros/{id}/custos (spec 12): o gasto da IA na nuvem com as conversas do número.
export interface CustosNumero {
  provedor: ProvedorAtendimento;
  hoje: number;
  ultimos_30_dias: number;
  // Primeiro dia dos 30 (AAAA-MM-DD).
  desde: string;
}

export type DiaSemana = 'seg' | 'ter' | 'qua' | 'qui' | 'sex' | 'sab' | 'dom';

// Faixa ["08:00", "12:00"]: inclui o início e exclui o fim.
export type FaixaHorario = [string, string];

// horario_json da config: {} = sempre fora do horário; dia ausente = sem faixas.
export type HorarioComercial = Partial<Record<DiaSemana, FaixaHorario[]>> & { feriados?: string[] };

// Só os campos enviados mudam no servidor.
export interface ConfigAtendimentoAlteracao {
  modo?: ModoAtendimento;
  limite_diario_usd?: number | null;
  agrupamento_s?: number;
  horario_json?: HorarioComercial;
  fuso?: string;
  carencia_s?: number;
  retorno_ia_min?: number;
  max_respostas_hora?: number;
  mensagem_transferencia?: string;
  // Spec 07. O grupo precisa estar na lista de grupos da instância (senão 422); null tira.
  max_turnos_ia?: number;
  grupo_interno_jid?: string | null;
  alerta_sem_resposta_min?: number;
  // Spec 12, só com o provedor nuvem. '' ou null esvaziam; o modelo null volta ao padrão.
  ia_instrucoes?: string | null;
  ia_base?: string | null;
  ia_modelo?: string | null;
  // Spec 27: outro número já de comandos, modo diferente de desligado ou cliente aguardando = 409.
  papel?: PapelNumero;
  // Até 100 telefones; inválido = 422 com a posição.
  comandos_autorizados?: string[];
}

// Grupo do WhatsApp de que a instância do número participa (para o grupo interno).
export interface GrupoWhatsapp {
  jid: string;
  nome: string;
}

// Fila "Aguardando atendente": conversa transferida que o atendente ainda não respondeu.
export interface ClienteAguardando {
  conversa_id: number;
  numero_id: number;
  numero_apelido: string;
  nome: string | null;
  // Só os dígitos (ou o jid, se não houver telefone).
  telefone: string;
  // Motivo para a equipe: o da empresa, ou o texto da transferência automática.
  motivo: string;
  desde: string;
  alertas_enviados: number;
  // Spec 41: o limite do número (minutos sem resposta), 10 se ele não tem config.
  alerta_sem_resposta_min?: number;
  ultima_mensagem: string | null;
}

// Transferências de verdade (modos com IA), por motivo.
export interface TransferenciasPorMotivo {
  empresa: number;
  limite_hora: number;
  erro_ia: number;
  muitos_turnos: number;
}

// --- Modo sombra: o que a empresa responderia, ao lado do que o atendente respondeu ---

export type AcaoEmpresa = 'responder' | 'nao_responder' | 'transferir';
export type AvaliacaoSugestao = 'boa' | 'aceitavel' | 'ruim';

export interface Sugestao {
  id: number;
  conversa_id: number;
  numero_id: number;
  numero_apelido: string;
  nome_cliente: string | null;
  telefone: string;
  // As mensagens do cliente que pediram a resposta, como o painel mostra; [] se já foram apagadas.
  mensagens_cliente: string[];
  // null quando o pedido falhou (erro preenchido).
  acao: AcaoEmpresa | null;
  mensagens: string[];
  motivo: string | null;
  mensagem_cliente: string | null;
  erro: string | null;
  http_status: number | null;
  duracao_ms: number | null;
  // Spec 12: de onde veio a sugestão; ausente num backend anterior.
  provedor?: ProvedorAtendimento;
  iniciado_em: string;
  concluido_em: string;
  resposta_atendente: string | null;
  respondida_em: string | null;
  avaliacao: AvaliacaoSugestao | null;
  avaliacao_nota: string | null;
}

export interface ResumoSugestoes {
  total: number;
  responder: number;
  nao_responder: number;
  transferir: number;
  falhas: number;
  avaliadas: number;
  boa: number;
  aceitavel: number;
  ruim: number;
  duracao_media_ms: number | null;
  // Spec 07; ausente num backend anterior.
  transferencias?: TransferenciasPorMotivo;
}

// --- Integração técnica (spec 17): GET /api/atendimento/integracao e o teste ---

// Um pedido ao endpoint da empresa que falhou: nada da conversa nem do cliente.
export interface ErroIntegracao {
  em: string | null;
  pedido_id: string;
  modo: 'sombra' | 'real';
  http_status: number | null;
  duracao_ms: number | null;
  erro: string;
  // Spec 28, só no modo gateway: o status do recibo do pedido
  gateway_status?: string | null;
}

// Spec 28: retorno do gateway descartado (sem conteúdo, só o código e o idPedido legível).
export interface RetornoDescartado {
  em: string;
  codigo: string;
  id_pedido: string | null;
}

export type ModoIntegracao = 'sincrono' | 'gateway';

// A configuração do servidor, sem nenhum segredo. No provedor nuvem, url, cabecalho_auth e
// auth_definida vêm nulos e erros vazio.
export interface SituacaoIntegracao {
  provedor: ProvedorAtendimento;
  configurado: boolean;
  url: string | null;
  cabecalho_auth: string | null;
  auth_definida: boolean | null;
  timeout_s: number;
  concorrencia: number;
  versao_contrato: number;
  erros: ErroIntegracao[];
  // Spec 28: ausente no sincrono (o contrato v1 de antes); no gateway, os dados dele, nunca um segredo
  modo_integracao?: ModoIntegracao;
  auth_url?: string | null;
  client_id_definido?: boolean;
  client_secret_definido?: boolean;
  chave_definida?: boolean;
  url_retorno?: string | null;
  token_valido_ate?: string | null;
  retornos_descartados?: RetornoDescartado[];
}

// Spec 42: a assistente técnica com IA da Integração técnica.
export interface SituacaoAssistente {
  configurada: boolean;
  modelo: string;
  tokens_do_mes: { entrada: number; saida: number; total: number };
  limites: { por_hora: number; por_dia: number; pergunta_max: number; rodadas: number; prazo_s: number };
}

// O que a IA consultou: a ferramenta, os argumentos e o tamanho da saída (a saída em si nunca é guardada).
export interface FonteAssistente {
  ferramenta: string;
  argumentos: Record<string, unknown>;
  tamanho_saida: number;
}

export interface FioAssistente {
  fio_id: string;
  titulo: string;
  mensagens: number;
  ultima_em: string;
}

export interface MensagemAssistente {
  id?: number;
  papel: 'user' | 'assistant';
  texto: string;
  criado_em?: string;
  fontes: FonteAssistente[];
}

export interface RespostaAssistente {
  fio_id: string;
  resposta: string;
  fontes: FonteAssistente[];
}

// Spec 28: as três etapas do Testar integração no modo gateway.
export interface EtapasTesteGateway {
  autenticacao: { ok: boolean; erro: string | null };
  envio: { ok: boolean; http_status: number | null; status: string | null; mensagem_id: string | null; erro: string | null };
  retorno: { situacao: 'recebido' | 'nao_chegou' | 'nao_aplicavel'; status: string | null; acao: string | null };
}

export interface ResultadoTesteGateway {
  ok: boolean;
  duracao_ms: number | null;
  etapas: EtapasTesteGateway;
}

export interface ResultadoTesteIntegracao {
  ok: boolean;
  http_status: number | null;
  duracao_ms: number | null;
  acao: AcaoEmpresa | null;
  mensagens: string[] | null;
  motivo: string | null;
  erro: string | null;
}

export interface Bloqueio {
  numero_id: number;
  jid: string;
  motivo: string | null;
  criado_em: string;
}

// DELETE /api/atendimento/contatos/{numero_id}/{jid} (spec 08): o que a exclusão por titular apagou.
export interface ExclusaoContato {
  conversas: number;
  mensagens: number;
  pedidos: number;
  eventos: number;
  uso_anonimizado: number;
}

// --- Indicadores do atendimento (spec 14): GET /api/atendimento/indicadores ---

// Mediana e p90 em segundos; null sem amostras.
export interface TemposIndicador {
  mediana_s: number | null;
  p90_s: number | null;
  amostras: number;
}

export interface VolumeIndicadores {
  conversas_atendidas: number;
  contatos_novos: number;
  mensagens_recebidas: number;
}

export interface IaIndicadores {
  // false: nenhum número com a IA respondendo no período (desligado ou sombra).
  ligada: boolean;
  conversas: number;
  resolvidas: number;
  // De 0 a 1; null sem conversas com a IA ligada.
  taxa: number | null;
}

export interface TemposIndicadores {
  rodadas: number;
  respondidas_ia: number;
  respondidas_colaborador: number;
  sem_resposta: number;
  primeira_resposta: TemposIndicador;
  primeira_resposta_ia: TemposIndicador;
  primeira_resposta_colaborador: TemposIndicador;
  espera_transferencia: TemposIndicador;
}

export interface TransferenciaPorMotivo {
  motivo: string;
  rotulo: string;
  total: number;
}

export interface TransferenciasIndicadores {
  total: number;
  por_motivo: TransferenciaPorMotivo[];
  sem_resposta: number;
  com_realerta: number;
  // Spec X lote 3 (DXL3.5): a equipe escreveu ou assumiu pelo painel; não é passagem e não entra em total nem em por_motivo
  assumidas_pela_equipe?: { total: number; conversas: number };
}

export interface TotaisIndicadores {
  volume: VolumeIndicadores;
  ia: IaIndicadores;
  tempos: TemposIndicadores;
  transferencias: TransferenciasIndicadores;
  fora_do_horario: { rodadas: number; respondidas: number };
}

export interface IndicadoresPorNumero {
  numero_id: number;
  apelido: string;
  conversas: number;
  respondidas_ia: number;
  transferencias_recebidas: number;
  primeira_resposta_colaborador: TemposIndicador;
  espera_transferencia: TemposIndicador;
  sem_resposta: number;
}

export interface IndicadoresPorDia {
  dia: string;
  conversas: number;
  respondidas_ia: number;
  respondidas_colaborador: number;
}

export interface SaudeIndicadores {
  numeros: {
    conectados: number;
    ativos: number;
    lista: {
      numero_id: number;
      apelido: string;
      status: StatusNumero;
      status_em: string | null;
      // Spec 32: ausentes no servidor anterior
      modo?: ModoAtendimento;
      papel?: PapelNumero;
    }[];
  };
  pedidos: number;
  falhas: { total: number; por_codigo: Record<string, number> };
  duracao_ms: { mediana: number | null; p90: number | null; amostras: number };
  descartadas: { total: number; por_motivo: Record<string, number> };
}

export interface SombraIndicadores {
  avaliadas: number;
  boa: number;
  taxa_boa: number | null;
}

export interface Indicadores extends TotaisIndicadores {
  periodo: { desde: string; ate: string; dias: number };
  numero_id: number | null;
  numeros: { numero_id: number; apelido: string }[];
  por_numero: IndicadoresPorNumero[];
  por_dia: IndicadoresPorDia[];
  // [dia da semana: 0 = segunda][hora 0..23]: mensagens recebidas dos clientes.
  mapa_hora: number[][];
  saude: SaudeIndicadores;
  sombra: SombraIndicadores;
  anterior: TotaisIndicadores & { desde: string; ate: string };
  sem_resposta_min: number;
}

export interface ConversaSemResposta {
  conversa_id: number;
  numero_id: number;
  numero_apelido: string;
  nome: string | null;
  estado: EstadoAtendimento;
  // Primeira mensagem da rodada que espera resposta, ou a transferência ainda sem o colaborador.
  desde: string;
  // A última mensagem do cliente; null se a retenção já a apagou.
  ultima_em: string | null;
  // Até 100 caracteres, com a mídia como "[imagem]".
  ultima_mensagem: string | null;
}

export interface SemRespostaAgora {
  total: number;
  sem_resposta_min: number;
  conversas: ConversaSemResposta[];
}

// --- Usuários do painel e permissões (spec 13) ---

// Funções do catálogo (permissoes.py). A grade mostra só as do perfil da instalação.
export type FuncaoPainel =
  | 'numeros'
  | 'conversas'
  | 'agentes'
  | 'servicos'
  | 'custos'
  | 'admins_whatsapp'
  | 'atendimento_indicadores'
  | 'atendimento_conversas'
  | 'atendimento_envio'
  | 'atendimento_envio_massa'
  | 'atendimento_fila'
  | 'atendimento_sombra'
  | 'atendimento_config'
  | 'atendimento_bloqueios'
  | 'atendimento_exclusao'
  | 'atendimento_integracao'
  | 'atendimento_assistente'
  | 'cliente_config'
  | 'cliente_equipe'
  | 'agenda'
  | 'logs';

// editar inclui ver; nenhum é a ausência da função em `permissoes`.
export type NivelPermissao = 'ver' | 'editar';
export type NivelNaGrade = 'nenhum' | NivelPermissao;

export type Permissoes = Partial<Record<FuncaoPainel, NivelPermissao>>;

export interface FuncaoDoCatalogo {
  funcao: FuncaoPainel;
  rotulo: string;
  // Os níveis que dá para conceder (Custos só tem ver; a exclusão de dados, só editar).
  niveis: NivelPermissao[];
}

// GET /api/eu: quem está logado, com as permissões efetivas já filtradas pelo perfil.
export interface Eu {
  tipo: 'master' | 'usuario';
  id: number | null;
  login: string | null;
  nome: string;
  trocar_senha: boolean;
  // Ausente só no administrador recém-logado, antes de o painel pedir o /api/eu (EuService).
  perfil?: PerfilInstalacao;
  permissoes: Permissoes;
  // Só para o administrador: as funções do perfil, para a grade de permissões.
  funcoes?: FuncaoDoCatalogo[];
}

export interface UsuarioPainel {
  id: number;
  login: string;
  nome: string;
  ativo: boolean;
  trocar_senha: boolean;
  criado_em: string;
  atualizado_em: string;
  ultimo_login_em: string | null;
  permissoes: Permissoes;
}

// A grade inteira vai no corpo: função ausente é nenhum.
export interface UsuarioEntrada {
  login: string;
  nome: string;
  ativo?: boolean;
  permissoes: Partial<Record<FuncaoPainel, NivelNaGrade>>;
}

// A senha provisória vem só nesta resposta (criar e redefinir) e nunca num GET.
export interface UsuarioCriado extends UsuarioPainel {
  senha_provisoria: string;
}

export interface SenhaProvisoria {
  senha_provisoria: string;
}

export interface LinhaAuditoria {
  id: number;
  // null: o administrador.
  usuario_id: number | null;
  login: string;
  // GET: só a leitura dos logs do servidor (spec 30)
  metodo: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  // O modelo da rota, como /api/numeros/{id}.
  rota: string;
  // Ids da rota; na leitura dos logs, os filtros usados
  alvo: Record<string, number | string> | null;
  status: number;
  criado_em: string;
}

// Spec 30: um registro de log do servidor.
export type NivelLog = 'INFO' | 'WARNING' | 'ERROR' | 'CRITICAL';

export interface LinhaLog {
  id: number;
  // Hora local do servidor, com milissegundos
  criado_em: string;
  nivel: NivelLog;
  origem: string;
  mensagem: string;
  traceback: string | null;
}

export interface PaginaLogs {
  itens: LinhaLog[];
  proximo: number | null;
}

export interface OrigensLogs {
  itens: string[];
}

export interface PaginaAuditoria {
  itens: LinhaAuditoria[];
  proximo: number | null;
}

// MINIMO_SENHA e MAXIMO_SENHA do backend (rotas.py).
export const LIMITES_SENHA = { minimo: 10, maximo: 128 } as const;

// Spec C1: o cliente novo criado pela equipe. A senha temporária só existe nesta resposta.
export type NichoDoCliente = 'estetica';

export interface ClienteNovo {
  nome: string;
  nicho: NichoDoCliente;
  responsavel: { nome: string; email: string };
}

export interface ClienteCriado {
  cliente_id: number;
  usuario_id: number;
  login: string;
  // null quando o convite saiu por e-mail (spec C, C2, D12): ninguém conhece a senha, a pessoa define a própria pelo link
  senha_temporaria: string | null;
}

export interface AceiteManualNovo {
  documento: string;
  versao: string;
  evidencia: string;
}

// Spec C1, D8: os documentos vigentes (GET /api/conta/termos) e os aceites do cliente.
export interface TermoVigente {
  documento: string;
  titulo: string;
  versao: string;
  sha256: string;
  exige_novo_aceite: boolean;
}

export interface ContaDoCliente {
  prefixo_conexao: string;
}

export interface AceiteDoCliente {
  documento: string;
  versao: string;
  aceito_em: string;
  origem: 'cadastro' | 'painel' | 'manual';
}

// Spec Suporte, S1: a lista de clientes da equipe (GET /api/equipe/suporte/clientes), lida da fotografia dos clientes: só contagens, estados e datas.
export type SeloDeAtencao = 'numero_desconectado' | 'falhas' | 'custo_80' | 'custo_100' | 'fotografia_falhou';

export interface ClienteDoSuporte {
  id: number;
  nome: string;
  situacao: string;
  assinatura: string | null;
  numeros_total: number | null;
  numeros_conectados: number | null;
  numero_pior_status: string | null;
  numero_pior_status_em: string | null;
  ultima_recebida_em: string | null;
  falhas_24h: number | null;
  esperando_agora: number | null;
  sem_resposta_agora?: number | null;
  custo_ia_mes_usd: number | null;
  limite_custo_ia_usd: number | null;
  custo_ia_percentual: number | null;
  inicio_do_teste: string | null;
  dia_do_teste: number | null;
  minutos_de_suporte_mes: number | null;
  calculado_em: string | null;
  atualizado_ha_s: number | null;
  erro_em: string | null;
  atencao: SeloDeAtencao[];
  // Spec X, lote 6 (X20): a equipe marcou a conta como teste (fora dos totais e dos dias de teste; só a equipe vê)
  conta_de_teste?: boolean;
  // Spec D, D3: o que falta na ficha cadastral vigente (campos obrigatórios); a lista traz pronto, sem um pedido por cliente
  dados_completos?: boolean;
  dados_faltando?: string[];
}

// Spec Suporte, S2: a ficha do cliente (GET /api/equipe/suporte/clientes/{id}) e o registro de atendimento do suporte.
export type CanalDoSuporte = 'whatsapp' | 'ligacao' | 'reuniao' | 'outro';

export interface FichaCobranca {
  vencimento: string;
  valor_centavos: number;
  forma: string;
  estado: string;
  pago_em: string | null;
}

export interface FichaAssinatura {
  estado: string;
  plano: string;
  plano_nome: string;
  preco_mensal_centavos: number;
  periodicidade: string;
  cortesia: boolean;
  teste_ate: string | null;
  criado_em: string;
  cobrancas: FichaCobranca[];
}

export interface FichaConta {
  razao_social: string | null;
  documento: string | null;
  email_cobranca: string | null;
  nicho: string | null;
  origem: string | null;
  aprovado_em: string | null;
  criado_em: string | null;
}

// Spec U5 lote 3, U7: uma linha é um grupo de aberturas seguidas (mesma pessoa, modo e motivo, até 15 min entre elas): aberto_em é a primeira abertura, fim o último encerramento ou vencimento
// (nulo enquanto algum acesso do grupo ainda vale), aberturas quantas foram e situacao o estado agora.
export type SituacaoDoAcesso = 'aberto' | 'encerrado' | 'vencido';

export interface FichaAcesso {
  membro: string;
  modo: 'ver' | 'editar';
  motivo: string | null;
  aberto_em: string;
  encerrado_em: string | null;
  fim: string | null;
  aberturas: number;
  situacao: SituacaoDoAcesso;
}

export interface AtendimentoDeSuporte {
  id: number;
  em: string;
  canal: CanalDoSuporte;
  minutos: number;
  resumo: string;
  membro: string;
}

// Spec K1: o cadastro por trás do cliente (clínica e responsável, do formulário) e o que a equipe ainda precisa fazer depois de aprovar.
export interface FichaCadastro {
  clinica: string | null;
  // telefone: a única fonte para exibir (dados cadastrais, ou o do formulário de ativação quando eles não têm); telefone_origem diz qual
  responsavel: { nome: string; email: string; whatsapp: string | null; telefone?: string | null; telefone_origem?: 'dados_cadastrais' | 'formulario' | null };
  formulario_estado: 'nenhum' | 'rascunho' | 'enviado';
  aprovado_por: string | null;
}

// aplicar_modelo: o cliente não recebeu o modelo do segmento; preencher_servicos: o modelo foi aplicado e falta "Serviços e preços" (U13)
export type ProximoPassoDaEquipe = 'aplicar_modelo' | 'preencher_servicos';

// Spec X, lote 2: as seis etapas da ativação feita pela equipe (o cliente acompanha). As duas manuais (servicos_conferidos e conversa_de_ativacao) a equipe marca; o resto o servidor calcula.
export type CodigoDaEtapa =
  | 'cadastro_aprovado'
  | 'servicos_conferidos'
  | 'conversa_de_ativacao'
  | 'whatsapp_conectado'
  | 'primeira_semana_acompanhada'
  | 'ia_respondendo';
export type EstadoDaEtapa = 'falta' | 'andamento' | 'feito';
export interface EtapaDaAtivacao {
  etapa: CodigoDaEtapa;
  estado: EstadoDaEtapa;
  // Só na conversa de ativação, quando a equipe combinou data e hora
  marcada_para?: string | null;
}

// Spec U14: a contagem de contas com a base em bloco único (a lista de clientes da equipe)
export interface BasesEmBlocoUnico {
  total: number;
  contas: { cliente_id: number; nome: string; numeros: number }[];
  clientes_com_falha: number;
}

// Spec X, lote 6 (X20): a última mudança da marca de conta de teste (quem, quando e por quê); a equipe vê, o cliente nunca
export interface MarcaDeContaDeTeste {
  marcada: boolean;
  motivo: string;
  em: string;
  por: string | null;
}

export interface ContaDeTesteMarcada {
  conta_de_teste: boolean;
  marca: MarcaDeContaDeTeste | null;
}

export interface FichaDoCliente {
  cliente: {
    id: number;
    nome: string;
    situacao: string;
    criado_em: string | null;
    conta_de_teste?: boolean;
    conta_de_teste_marca?: MarcaDeContaDeTeste | null;
  };
  cadastro?: FichaCadastro | null;
  proximo_passo?: ProximoPassoDaEquipe | null;
  ativacao?: EtapaDaAtivacao[] | null;
  // Spec U14: os números cuja base ainda é um texto só em "Outras informações" (só id e apelido)
  bases_em_bloco_unico?: { numero_id: number; apelido: string | null }[];
  conta: FichaConta | null;
  assinatura: FichaAssinatura | null;
  resumo: Omit<ClienteDoSuporte, 'id' | 'nome' | 'situacao'> | null;
  avisos: Record<string, { total: number; ultimo_em: string }>;
  acessos: FichaAcesso[];
  suporte: { minutos_mes: number; ultimos: AtendimentoDeSuporte[] };
}

export interface AtendimentoNovo {
  em?: string;
  canal: CanalDoSuporte;
  minutos: number;
  resumo: string;
}

// Spec C, C2: o cadastro por e-mail
export interface ConfigDaConta {
  cadastro_aberto: boolean;
  google: boolean;
  email: boolean;
  // Spec medicao-do-cadastro: só vem com o Umami e/ou o pixel da Meta ligados no servidor
  medicao?: ConfigDaMedicao;
  // Spec CN, CN2: a identificação da empresa (dados públicos do CNPJ) para o rodapé das telas públicas e do painel
  empresa?: EmpresaPublica;
}

export interface EmpresaPublica {
  razao_social: string;
  cnpj: string;
  endereco: string;
  email: string;
}

export interface ConfigDaMedicao {
  umami?: { script_url: string; website_id: string };
  meta_pixel?: { id: string };
}

export interface CadastroIn {
  nome: string;
  email: string;
  // campo isca: escondido, fica vazio (um robô o preenche)
  site: string;
}

export interface SituacaoDaConta {
  situacao: string;
  formulario: 'nenhum' | 'rascunho' | 'enviado';
  aceites_pendentes: { documento: string; titulo: string; versao: string }[];
  // Spec U4: o contato do suporte; whatsapp só quando configurado no servidor (só dígitos, com o país)
  suporte?: { email: string; whatsapp: string | null };
}

// Spec Suporte, S3: o "ver como" em aba separada, com faixa e confirmação de editar
export type ModoDoAcesso = 'ver' | 'editar';

export interface AcessoAtual {
  acesso_id: number;
  cliente_id: number;
  cliente_nome: string;
  modo: ModoDoAcesso;
  expira_em: string;
}

export interface AcessoAberto {
  token: string;
  expira_em: string;
  cliente_id: number;
  modo: ModoDoAcesso;
}

// Spec C, C3: o formulário de ativação (GET/PUT /api/conta/ativacao) e a fila de aprovação da equipe (/api/equipe/cadastros).
export type CampoDoFormulario =
  | 'nome_da_clinica'
  | 'razao_social'
  | 'documento'
  | 'cidade'
  | 'nicho'
  | 'whatsapp'
  | 'horario_de_atendimento'
  | 'conversas_por_dia'
  | 'servicos_e_precos'
  | 'perguntas_frequentes'
  | 'como_conheceu';

export type RespostasDoFormulario = Partial<Record<CampoDoFormulario, string>>;

export type FaixaDeConversas = 'menos_de_10' | '10_a_30' | '31_a_100' | 'mais_de_100';

export interface FormularioDeAtivacao {
  estado: 'nenhum' | 'rascunho' | 'enviado';
  versao_do_formulario: number;
  enviado_em: string | null;
  atualizado_em: string | null;
  respostas: RespostasDoFormulario;
  // os documentos que o envio aceita, na versão vigente
  aceites_do_envio: { documento: string; titulo: string; versao: string }[];
}

export interface ResumoDoCadastro {
  id: number;
  nome: string;
  situacao: string;
  origem: string;
  nicho: string;
  criado_em: string;
  responsavel: { nome: string; email: string };
  formulario: {
    estado: 'nenhum' | 'rascunho' | 'enviado';
    enviado_em: string | null;
    resumo: { nome_da_clinica: string | null; cidade: string | null; conversas_por_dia: string | null };
  };
  aceites_em_dia: boolean;
  abaixo_do_criterio: boolean;
  // Spec I, I4: algum número do cliente tem "Serviços e preços" na base da IA
  base_da_ia_preenchida: boolean;
}

// Spec H: GET /api/equipe/atualizacoes, do novidades.md da imagem (a mais recente primeiro). `data` é AAAA-MM-DD.
export interface AtualizacaoDoSistema {
  data: string;
  titulo: string;
  para: ('clientes' | 'equipe')[];
  linhas: string[];
  o_que_fazer: string | null;
  pr: number | null;
  numero: number; // posição contando da mais antiga (#1)
}

export interface ListaDeAtualizacoes {
  atualizacoes: AtualizacaoDoSistema[];
}

export interface FilaDeCadastros {
  aprovados_na_semana: number;
  cadastros: ResumoDoCadastro[];
}

// Spec LD (LD3): os leads do site, de GET /api/equipe/leads. O WhatsApp vem só dígitos (55 + DDD + número); link_conversa é o wa.me com a mensagem sugerida.
export type StatusDoLead = 'novo' | 'em_contato' | 'virou_cliente' | 'perdido';
export type NichoDoLead = 'estetica' | 'marcenaria' | 'imobiliaria' | 'outro';
export type VolumeDoLead = 'ate_20' | '20_50' | 'mais_50';
export type MotivoDaPerda = 'sem_resposta' | 'sem_interesse' | 'preco' | 'fora_do_perfil' | 'pediu_para_nao_contatar' | 'outro';

export interface LeadDoSite {
  id: number;
  nome: string;
  whatsapp: string;
  nicho: NichoDoLead;
  volume: VolumeDoLead | null;
  // O caminho da página de origem ("/estetica/") ou "manual"
  pagina: string;
  campanha: Partial<Record<'utm_source' | 'utm_medium' | 'utm_campaign' | 'utm_content' | 'utm_term' | 'fonte', string>>;
  status: StatusDoLead;
  motivo_perda: MotivoDaPerda | null;
  nota: string | null;
  envios: number;
  politica_versao: string;
  criado_em: string;
  atualizado_em: string;
  primeiro_contato_em: string | null;
  link_conversa: string;
}

export interface ListaDeLeads {
  leads: LeadDoSite[];
  total: number;
  pagina: number;
  por_pagina: number;
  // Quantos leads estão em "novo", sem depender dos filtros (o contador do menu)
  novos: number;
}

export interface FiltroDeLeads {
  // Vazio: todos os status
  status: StatusDoLead[];
  nicho: NichoDoLead | '';
  // 0: todo o período
  dias: number;
  busca: string;
  pagina: number;
}

export interface LeadNovoEntrada {
  nome: string;
  whatsapp: string;
  nicho: NichoDoLead;
  volume: VolumeDoLead | null;
}

export interface AlteracaoDoLead {
  status?: StatusDoLead;
  motivo_perda?: MotivoDaPerda | null;
  nota?: string | null;
}

// Spec K1, G3: os aprovados dos últimos 7 dias (GET /api/equipe/cadastros/aprovados), com quem aprovou e quando.
export interface AprovadoDoCadastro extends ResumoDoCadastro {
  aprovado_em: string | null;
  aprovado_por: string | null;
}

export interface ListaDeAprovados {
  aprovados_na_semana: number;
  cadastros: AprovadoDoCadastro[];
}

export interface FichaDoCadastro extends ResumoDoCadastro {
  aprovado_em: string | null;
  // Spec K1: quem aprovou (nome do membro) e o próximo passo da equipe (null quando não há)
  aprovado_por?: string | null;
  proximo_passo?: ProximoPassoDaEquipe | null;
  ativacao?: EtapaDaAtivacao[] | null;
  recusado_em: string | null;
  motivo_da_recusa: string | null;
  respostas: RespostasDoFormulario;
  aceites: { documento: string; versao: string; aceito_em: string; origem: string }[];
  aprovados_na_semana: number;
  // Spec U, D8: outros cadastros com o mesmo WhatsApp (só aviso); ausente num backend anterior
  whatsapp_em_outros_cadastros?: { id: number; nome: string; situacao: string }[];
}

export interface DecisaoDoCadastro {
  ok: boolean;
  email_enviado: boolean;
}

// Spec D, D3: os dados cadastrais do cliente como a equipe vê (GET /api/equipe/clientes/{id}/dados-cadastrais): a versão vigente, o histórico e a situação no Asaas.
export type CampoCadastral =
  | 'tipo_pessoa'
  | 'nome_do_negocio'
  | 'nome_legal'
  | 'documento'
  | 'responsavel_nome'
  | 'responsavel_papel'
  | 'responsavel_telefone'
  | 'responsavel_email'
  | 'responsavel_cpf'
  | 'cep'
  | 'logradouro'
  | 'numero'
  | 'complemento'
  | 'bairro'
  | 'cidade'
  | 'uf'
  | 'codigo_ibge'
  | 'email_fiscal';

export type DadosCadastrais = Record<CampoCadastral, string | null>;

export interface VersaoDosDados {
  versao: number;
  criado_em: string;
  alterado_por_tipo: 'cliente' | 'equipe' | 'sistema';
  alterado_por_id: number | null;
  alterado_por_login: string | null;
  origem: 'painel' | 'equipe' | 'aprovacao' | 'migracao';
  campos_alterados: CampoCadastral[];
  dados: DadosCadastrais;
}

export interface DadosCadastraisDaEquipe {
  versao: number | null;
  atualizado_em: string | null;
  dados: DadosCadastrais;
  completo: boolean;
  faltando: CampoCadastral[];
  pode_trocar_documento: boolean;
  somente_leitura: boolean;
  historico: VersaoDosDados[];
  asaas: { ligado: boolean; pendente: boolean };
}

export type ResultadoDoCep =
  | { estado: 'achado'; logradouro: string; bairro: string; cidade: string; uf: string; codigo_ibge: string }
  | { estado: 'nao_encontrado' }
  | { estado: 'indisponivel' };
