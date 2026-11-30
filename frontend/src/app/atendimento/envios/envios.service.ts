import { Injectable, inject } from '@angular/core';
import { CONTEXTO_DOS_ENVIOS } from './contexto-dos-envios';
import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  DetalheLoteEnvio,
  EstadoItemEnvio,
  EstadoLote,
  LoteEnvio,
  NovoEnvio,
  PreviaEnvio,
} from '../../core/api';

const BASE = '/api/atendimento/envios';

// O detalhe se atualiza neste intervalo enquanto o lote está em andamento.
export const INTERVALO_ENVIO_MS = 10_000;

// Cópias das regras do servidor (modulos/atendimento/envio_massa.py): trocar lá exige trocar aqui.
export const LIMITES_ENVIO = {
  intervaloMin: 30, // INTERVALO_MIN_LIMITE
  intervaloMax: 3600, // INTERVALO_MAX_LIMITE
  folga: 10, // INTERVALO_FOLGA
  intervaloMinPadrao: 30,
  intervaloMaxPadrao: 200,
  janelaInicioPadrao: '08:00',
  janelaFimPadrao: '20:00',
  janelaAbreAPartirDe: '06:00', // JANELA_ABRE_A_PARTIR_DE
  janelaFechaAte: '22:00', // JANELA_FECHA_ATE
  janelaMinMinutos: 60, // JANELA_MIN_MINUTOS
  destinatarios: 500, // MAX_DESTINATARIOS
  porNumeroPorDia: 500, // MAX_POR_NUMERO_POR_DIA
  valoresRecebidos: 2000, // MAX_VALORES_RECEBIDOS
  tamanhoDoValor: 40, // MAX_TAMANHO_DO_VALOR
  texto: 10000, // envio.py, LIMITE_TEXTO
  nome: 100, // MAX_NOME
  arquivoBytes: 1024 * 1024, // o CSV lido no navegador
};

export const ROTULO_ESTADO_LOTE: Record<EstadoLote, string> = {
  em_andamento: 'Em andamento',
  pausado: 'Pausado',
  cancelado: 'Cancelado',
  concluido: 'Concluído',
};

export const ICONE_ESTADO_LOTE: Record<EstadoLote, string> = {
  em_andamento: 'pi-play',
  pausado: 'pi-pause',
  cancelado: 'pi-times-circle',
  concluido: 'pi-check-circle',
};

export const TAG_ESTADO_LOTE: Record<EstadoLote, string> = {
  em_andamento: 'otz-tag--andamento',
  pausado: 'otz-tag--externo',
  cancelado: 'otz-tag--neutra',
  concluido: 'otz-tag--concluido',
};

export const ROTULO_ESTADO_ITEM: Record<EstadoItemEnvio, string> = {
  pendente: 'Pendente',
  enviando: 'Enviando',
  enviado: 'Enviado',
  falhou: 'Falhou',
  incerto: 'Incerto',
  pulado: 'Pulado',
  cancelado: 'Cancelado',
};

export const ICONE_ESTADO_ITEM: Record<EstadoItemEnvio, string> = {
  pendente: 'pi-clock',
  enviando: 'pi-spinner',
  enviado: 'pi-check',
  falhou: 'pi-exclamation-circle',
  incerto: 'pi-question-circle',
  pulado: 'pi-minus-circle',
  cancelado: 'pi-times',
};

export const TAG_ESTADO_ITEM: Record<EstadoItemEnvio, string> = {
  pendente: 'otz-tag--neutra',
  enviando: 'otz-tag--andamento',
  enviado: 'otz-tag--concluido',
  falhou: 'otz-tag--erro',
  incerto: 'otz-tag--erro',
  pulado: 'otz-tag--externo',
  cancelado: 'otz-tag--neutra',
};

// Códigos fixos do servidor (nunca texto da Evolution).
export const ROTULO_MOTIVO_ITEM: Record<string, string> = {
  sem_whatsapp: 'o telefone não tem WhatsApp',
  bloqueado: 'contato bloqueado neste número',
  silenciada: 'conversa silenciada',
  ia_desligada: 'a IA não responde este contato',
  tentativas: 'sem conexão após 3 tentativas',
  recusado: 'o WhatsApp recusou o envio',
  interrompido: 'o bot reiniciou no meio do envio; confira no celular (não é refeito)',
  cancelado: 'o envio foi cancelado',
  conversa_indisponivel: 'a conversa deste telefone não aceita envio',
};

export const ROTULO_MOTIVO_PAUSA: Record<string, string> = {
  manual: 'Pausado por uma pessoa.',
  numero_desconectado: 'O número desconectou. Reconecte o número e retome.',
  falhas_seguidas: 'Cinco envios seguidos falharam. Confira o número e retome.',
  funcao_desligada: 'A função Envio em massa foi desligada para este cliente. Fale com a equipe para liberar de novo.',
};

export const ROTULO_MOTIVO_INVALIDO: Record<string, string> = {
  sem_digitos: 'sem dígitos',
  tamanho_invalido: 'tamanho inválido (use DDD e número)',
  fora_do_brasil: 'só telefones do Brasil (+55)',
  ddd_invalido: 'DDD inválido',
  numero_invalido: 'número inválido (celular começa com 9; fixo, com 2 a 5)',
};

// Códigos de erro do servidor (detail) que a tela traduz.
export const ERRO_ENVIO: Record<string, string> = {
  aceite_obrigatorio: 'Marque que os destinatários autorizaram receber mensagens.',
  texto_invalido: 'Revise a mensagem.',
  chave_invalida: 'Não foi possível criar o envio. Tente de novo.',
  chave_reutilizada: 'Não foi possível criar o envio. Tente de novo.',
  intervalo_invalido: 'Revise o intervalo entre os envios.',
  janela_invalida: 'Revise a janela de horário.',
  sem_destinatarios: 'Nenhum telefone válido na lista.',
  muitos_destinatarios: `Um envio aceita até ${LIMITES_ENVIO.destinatarios} destinatários válidos.`,
  lote_ativo_no_numero:
    'Este número já tem um envio em andamento ou pausado. Cancele ou conclua antes de criar outro.',
  numero_indisponivel: 'O número não está conectado.',
  numero_nao_encontrado: 'O número não existe mais.',
  lote_nao_encontrado: 'O envio não existe mais.',
  transicao_invalida: 'Esta ação não vale para o estado atual do envio.',
};

@Injectable({ providedIn: 'root' })
export class EnviosService {
  private readonly http = inject(HttpClient);
  // Spec O, O5: na aba Envio em massa da ficha, os pedidos levam o token do acesso da equipe ao cliente (a aba provê uma instância própria deste serviço)
  private readonly contexto = inject(CONTEXTO_DOS_ENVIOS, { optional: true });

  private opcoes(params?: HttpParams): { params?: HttpParams; context?: HttpContext } {
    return { params, context: this.contexto?.httpContext?.() };
  }

  listar(filtro: { numeroId?: number | null; estado?: EstadoLote | null } = {}): Observable<LoteEnvio[]> {
    let params = new HttpParams();
    if (filtro.numeroId) params = params.set('numero_id', filtro.numeroId);
    if (filtro.estado) params = params.set('estado', filtro.estado);
    return this.http.get<LoteEnvio[]>(BASE, this.opcoes(params));
  }

  detalhe(id: number, limite = 200, depoisDe = -1): Observable<DetalheLoteEnvio> {
    const params = new HttpParams().set('limite', limite).set('depois_de', depoisDe);
    return this.http.get<DetalheLoteEnvio>(`${BASE}/${id}`, this.opcoes(params));
  }

  previa(
    numeroId: number,
    numeros: string[],
    intervaloMin: number,
    intervaloMax: number,
  ): Observable<PreviaEnvio> {
    return this.http.post<PreviaEnvio>(
      `${BASE}/previa`,
      {
        numero_id: numeroId,
        numeros,
        intervalo_min_s: intervaloMin,
        intervalo_max_s: intervaloMax,
      },
      this.opcoes(),
    );
  }

  criar(envio: NovoEnvio): Observable<DetalheLoteEnvio> {
    return this.http.post<DetalheLoteEnvio>(BASE, envio, this.opcoes());
  }

  pausar(id: number): Observable<DetalheLoteEnvio> {
    return this.http.post<DetalheLoteEnvio>(`${BASE}/${id}/pausar`, {}, this.opcoes());
  }

  retomar(id: number): Observable<DetalheLoteEnvio> {
    return this.http.post<DetalheLoteEnvio>(`${BASE}/${id}/retomar`, {}, this.opcoes());
  }

  cancelar(id: number): Observable<DetalheLoteEnvio> {
    return this.http.post<DetalheLoteEnvio>(`${BASE}/${id}/cancelar`, {}, this.opcoes());
  }
}

// "H h M min" da estimativa: arredonda os minutos para cima.
export function duracaoLegivel(segundos: number): string {
  const minutos = Math.max(1, Math.ceil(segundos / 60));
  if (minutos < 60) return `${minutos} min`;
  const horas = Math.floor(minutos / 60);
  const resto = minutos % 60;
  return resto ? `${horas} h ${resto} min` : `${horas} h`;
}

const ENCERRADOS: EstadoItemEnvio[] = ['enviado', 'falhou', 'incerto', 'pulado', 'cancelado'];

function contagem(lote: Pick<LoteEnvio, 'contagens'>, estado: EstadoItemEnvio): number {
  return Object.hasOwn(lote.contagens, estado) ? (lote.contagens[estado] ?? 0) : 0;
}

// Quantos já têm desfecho (enviado, falhou, incerto, pulado ou cancelado) sobre o total: a barra de progresso.
export function progressoDoLote(lote: Pick<LoteEnvio, 'total' | 'contagens'>): { feitos: number; total: number } {
  return { feitos: ENCERRADOS.reduce((soma, e) => soma + contagem(lote, e), 0), total: lote.total };
}

export function enviadosDoLote(lote: Pick<LoteEnvio, 'contagens'>): number {
  return contagem(lote, 'enviado');
}

export function contagemDoLote(lote: Pick<LoteEnvio, 'contagens'>, estado: EstadoItemEnvio): number {
  return contagem(lote, estado);
}

// "5511900000001" → "11 90000-0001".
export function telefoneEnvio(telefone: string): string {
  if (/^55\d{11}$/.test(telefone)) return `${telefone.slice(2, 4)} ${telefone.slice(4, 9)}-${telefone.slice(9)}`;
  if (/^55\d{10}$/.test(telefone)) return `${telefone.slice(2, 4)} ${telefone.slice(4, 8)}-${telefone.slice(8)}`;
  return telefone;
}
