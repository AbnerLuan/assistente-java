import { HorarioDoCliente } from '../configurar.service';

// Spec AG2: os DTOs das rotas /api/cliente/agenda/... (snake_case, como o servidor manda).
export type ModoDaIa = 'marca' | 'sugere' | 'desligada';
export type TipoDeRecurso = 'profissional' | 'sala' | 'equipamento';

export interface AgendaDaConfiguracao {
  nome: string;
  fuso: string;
  expediente: HorarioDoCliente | null;
  ativa: boolean;
  ligada_em: string | null;
  modo_ia: ModoDaIa;
  antecedencia_min: number;
  horizonte_dias: number;
  passo_min: number;
  ofertas: number;
  max_futuros_por_contato: number;
  ia_altera_ate_horas: number;
  distribuicao: 'equilibrio' | 'prioridade';
  sugerir_apos_faltas: number | null;
  pendente_validade_min: number;
  confirmacao_ativa: boolean;
  confirmacao_hora: string;
  lembrete_min_antes: number | null;
  lista_de_espera: boolean;
  texto_confirmacao: string | null;
  texto_lembrete: string | null;
  // Spec AG5: a hora (HH:MM) do aviso "sem confirmação" ao grupo da equipe
  aviso_sem_confirmacao_hora?: string;
}

export interface RecursoDaAgenda {
  id: number;
  tipo: TipoDeRecurso;
  nome: string;
  expediente: HorarioDoCliente | null;
  ordem: number;
  ativo: boolean;
  compromissos_futuros: number;
}

export interface ServicoDaAgenda {
  id: number;
  nome: string;
  duracao_min: number;
  pausa_inicio_min: number | null;
  pausa_min: number | null;
  intervalo_depois_min: number;
  ia_pode_marcar: boolean;
  nota_para_ia: string | null;
  ativo: boolean;
  recurso_ids: number[];
  compromissos_futuros: number;
}

export interface ConfiguracaoDaAgendaOut {
  agenda: AgendaDaConfiguracao;
  recursos: RecursoDaAgenda[];
  servicos: ServicoDaAgenda[];
  fusos?: unknown[];
}

// Entradas: parciais; ativa e ligada_em não entram (ligar e desligar têm rota própria)
export type AgendaConfigIn = Partial<
  Omit<AgendaDaConfiguracao, 'ativa' | 'ligada_em'>
>;
export type RecursoDaAgendaIn = Partial<Omit<RecursoDaAgenda, 'id' | 'compromissos_futuros'>>;
export type ServicoDaAgendaIn = Partial<Omit<ServicoDaAgenda, 'id' | 'compromissos_futuros'>>;

export interface SituacaoDaAgenda {
  ativa: boolean;
  ligada_em: string | null;
}

export interface SugestaoDeServicos {
  nomes: string[];
  motivo: 'sem_servicos_na_base' | null;
}

// A lista de durações do serviço (minutos); fora dela vale "Outra" (5 a 480)
export const DURACOES_DO_SERVICO = [15, 20, 30, 40, 45, 50, 60, 75, 90, 120, 150, 180, 240];
export const DURACAO_MINIMA = 5;
export const DURACAO_MAXIMA = 480;
export const LIMITE_DO_NOME_DO_SERVICO = 80;
export const LIMITE_DO_NOME_DA_PESSOA = 60;
export const LIMITE_DA_NOTA = 200;
export const LIMITE_DE_PROFISSIONAIS = 20;

// ---- Spec AG3: o calendário (rotas /api/cliente/agenda/... de leitura e de operação) ----
export type SituacaoDoCompromisso = 'pendente' | 'marcado' | 'confirmado' | 'atendido' | 'faltou' | 'cancelado';
export type OrigemDoCompromisso = 'ia' | 'painel' | 'grupo';
// As ações válidas agora, pela máquina de estados do servidor (a tela não recalcula): o nome é o da rota
export type AcaoDoCompromisso = 'aprovar' | 'confirmar' | 'mover' | 'cancelar' | 'atendido' | 'falta';
export type AvisoDaPrevia = 'fora_do_expediente' | 'em_bloqueio' | 'fora_do_expediente_de_quem_atende';
export type DesfechoDoAviso = 'enviado' | 'incerto' | 'falhou';

export interface RecursoDoCalendario {
  id: number;
  tipo: TipoDeRecurso;
  nome: string;
  ordem: number;
  expediente: HorarioDoCliente | null;
  // Falso: recurso desativado que ainda tem compromisso na janela (o servidor o manda para a coluna não sumir); ausente vale ativo
  ativo?: boolean;
}

export interface ServicoDoCalendario {
  id: number;
  nome: string;
  duracao_min: number;
  recurso_ids: number[];
}

// GET /api/cliente/agenda
export interface CalendarioDaAgenda {
  // Spec AG9: modo_ia para avisar quando a agenda está ligada e a IA não usa
  agenda: { fuso: string; ativa: boolean; modo_ia: ModoDaIa; passo_min: number; expediente: HorarioDoCliente | null };
  recursos: RecursoDoCalendario[];
  servicos: ServicoDoCalendario[];
  pode_configurar: boolean;
  pode_avisar_contato: boolean;
  pode_abrir_conversa: boolean;
  // Hoje no fuso da agenda (AAAA-MM-DD)
  hoje: string;
}

export interface CompromissoOut {
  id: number;
  // ISO-8601 com o deslocamento do fuso da agenda
  inicio: string;
  fim: string;
  data_local: string;
  hora_local: string;
  hora_fim_local: string;
  situacao: SituacaoDoCompromisso;
  origem: OrigemDoCompromisso;
  encaixe: boolean;
  servico: { id: number; nome: string } | null;
  titulo: string | null;
  // faltas_12_meses (AG5): as faltas da conversa nos últimos 12 meses (0 sem conversa)
  contato: { nome: string; telefone: string | null; conversa_id: number | null; faltas_12_meses?: number };
  recursos: { id: number; tipo: TipoDeRecurso; nome: string }[];
  observacao: string | null;
  pendente_ate: string | null;
  acoes: AcaoDoCompromisso[];
}

export interface BloqueioOut {
  id: number;
  recurso_id: number | null;
  inicio: string;
  fim: string;
  motivo: string | null;
  origem: string;
}

export interface HorarioSugerido {
  inicio: string;
  fim: string;
  data_local: string;
  hora_local: string;
  recursos: { id: number; tipo: TipoDeRecurso; nome: string }[];
  texto: string;
}

export interface MarcacaoIn {
  servico_id: number | null;
  titulo?: string;
  duracao_min?: number;
  // "AAAA-MM-DDTHH:MM", no fuso da agenda
  inicio: string;
  // Ids; ausente = qualquer um
  recursos: Partial<Record<TipoDeRecurso, number>>;
  contato: { conversa_id?: number; nome: string; telefone?: string };
  observacao: string;
  encaixe: boolean;
}

export type PreviaIn = MarcacaoIn & { compromisso_id?: number };

export interface ConflitoDaPrevia {
  compromisso_id: number;
  inicio: string;
  fim: string;
  hora_local?: string;
  contato_nome: string;
  servico_nome: string | null;
  recurso_nome: string;
}

export interface PreviaOut {
  fim: string;
  recursos: { id: number; tipo: TipoDeRecurso; nome: string }[];
  conflitos: ConflitoDaPrevia[];
  avisos: AvisoDaPrevia[];
}

export interface MoverIn {
  inicio: string;
  recursos?: Partial<Record<TipoDeRecurso, number>>;
  encaixe: boolean;
}

export interface CancelarOut {
  compromisso: CompromissoOut;
  aviso: DesfechoDoAviso | null;
}

export interface BloqueioIn {
  recurso_id: number | null;
  dia_inteiro: boolean;
  de: string;
  ate?: string;
  inicio?: string;
  fim?: string;
  motivo: string;
}

export interface PreviaDoBloqueio {
  compromissos: CompromissoOut[];
}

export interface HojeNaAgenda {
  data: string;
  ativa: boolean;
  modo_ia: ModoDaIa;
  total: number;
  confirmados: number;
  sem_confirmacao: number;
  pendentes: {
    total: number;
    itens: { id: number; inicio: string; hora_local: string; data_local: string; contato_nome: string; servico_nome: string | null }[];
  };
  marcados_pela_ia_7_dias: number;
}

export const VISOES = ['dia', 'semana', 'lista'] as const;
export type VisaoDaAgenda = (typeof VISOES)[number];

export const LIMITE_DO_NOME_DO_CONTATO = 120;
export const LIMITE_DO_TITULO = 80;
export const LIMITE_DA_OBSERVACAO = 300;
export const LIMITE_DO_MOTIVO = 80;
export const MAXIMO_DE_DIAS_DO_BLOQUEIO = 60;
export const AVISO_DE_SAUDE = 'Não escreva assunto de saúde aqui. Esta nota é só da equipe.';

// ---- Spec AG5: o relatório Agenda › Faltas (GET /api/cliente/agenda/faltas?de=&ate=) ----
export interface FaltasPorServico {
  servico_id: number | null;
  nome: string;
  total: number;
  atendidos: number;
  faltas: number;
  sem_registro: number;
  // Percentual com uma casa: faltas sobre atendidos mais faltas
  taxa: number;
}

export interface RelatorioDeFaltas {
  de: string;
  ate: string;
  total: number;
  atendidos: number;
  faltas: number;
  sem_registro: number;
  taxa: number;
  por_servico: FaltasPorServico[];
}

// O texto do contador do cartão: "2 faltas nos últimos 12 meses" (nada com zero)
export function textoDasFaltas(n: number | undefined): string | null {
  if (!n || n < 1) return null;
  return `${n} ${n === 1 ? 'falta' : 'faltas'} nos últimos 12 meses`;
}

// ---- Spec AG6: Agenda › Lista de espera (GET/POST /api/cliente/agenda/espera, DELETE /api/cliente/agenda/espera/{id}) ----
export type SituacaoDaEntrada = 'ativa' | 'ofertada';
export const DIAS_DA_SEMANA: { valor: string; rotulo: string }[] = [
  { valor: 'seg', rotulo: 'Seg' },
  { valor: 'ter', rotulo: 'Ter' },
  { valor: 'qua', rotulo: 'Qua' },
  { valor: 'qui', rotulo: 'Qui' },
  { valor: 'sex', rotulo: 'Sex' },
  { valor: 'sab', rotulo: 'Sáb' },
  { valor: 'dom', rotulo: 'Dom' },
];
export const PERIODOS_DO_DIA: { valor: string; rotulo: string }[] = [
  { valor: 'manha', rotulo: 'Manhã' },
  { valor: 'tarde', rotulo: 'Tarde' },
  { valor: 'noite', rotulo: 'Noite' },
];

export interface EntradaDaEspera {
  id: number;
  conversa_id: number;
  contato: string;
  servico_id: number;
  servico: string;
  recurso_id: number | null;
  recurso: string | null;
  // O que a pessoa pediu em português ("às quintas, à tarde"); vazio: qualquer horário
  preferencia: string;
  dias: string[];
  periodos: string[];
  situacao: SituacaoDaEntrada;
  // Só com a situação ofertada (ISO-8601 com o deslocamento do fuso da agenda)
  ofertado_inicio: string | null;
  ofertado_ate: string | null;
  valido_ate: string;
  origem: 'ia' | 'painel' | 'grupo';
  criado_em: string;
}

export interface ListaDeEsperaOut {
  ligada: boolean;
  // Horários que a lista de espera recuperou nos últimos dias_do_indicador
  recuperados: number;
  dias_do_indicador: number;
  entradas: EntradaDaEspera[];
}

export interface EntradaIn {
  conversa_id?: number;
  nome?: string;
  telefone?: string;
  servico_id: number;
  recurso_id?: number;
  dias?: string[];
  periodos?: string[];
}

// "10/12 às 15:00" a partir do ISO com deslocamento (o fuso da agenda vale: lê os números da própria string)
export function horaDaOferta(iso: string | null): string {
  const m = iso?.match(/^\d{4}-(\d{2})-(\d{2})T(\d{2}:\d{2})/);
  return m ? `${m[2]}/${m[1]} às ${m[3]}` : '';
}
