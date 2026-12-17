import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { EMPTY, Observable, Subscription, catchError, of, switchMap, timer } from 'rxjs';
import { AlteracaoDoLead, FiltroDeLeads, LeadDoSite, LeadNovoEntrada, ListaDeLeads, MotivoDaPerda, NichoDoLead, StatusDoLead, VolumeDoLead } from '../../core/api';
import { mensagemErro } from '../../shared/erro';

const ROTA = '/api/equipe/leads';

// O contador "novos" do menu se atualiza neste intervalo enquanto o painel está aberto para a equipe.
export const INTERVALO_LEADS_NOVOS_MS = 60_000;

export const STATUS_DO_LEAD: { valor: StatusDoLead; rotulo: string; classe: string }[] = [
  { valor: 'novo', rotulo: 'Novo', classe: 'otz-tag--novo' },
  { valor: 'em_contato', rotulo: 'Em contato', classe: 'otz-tag--andamento' },
  { valor: 'virou_cliente', rotulo: 'Virou cliente', classe: 'otz-tag--concluido' },
  { valor: 'perdido', rotulo: 'Perdido', classe: 'otz-tag--neutra' },
];

export const NICHOS_DO_LEAD: { valor: NichoDoLead; rotulo: string }[] = [
  { valor: 'estetica', rotulo: 'Estética' },
  { valor: 'marcenaria', rotulo: 'Marcenaria/planejados' },
  { valor: 'imobiliaria', rotulo: 'Imobiliária' },
  { valor: 'outro', rotulo: 'Outro' },
];

export const VOLUMES_DO_LEAD: { valor: VolumeDoLead; rotulo: string }[] = [
  { valor: 'ate_20', rotulo: 'Até 20' },
  { valor: '20_50', rotulo: '20 a 50' },
  { valor: 'mais_50', rotulo: 'Mais de 50' },
];

export const MOTIVOS_DA_PERDA: { valor: MotivoDaPerda; rotulo: string }[] = [
  { valor: 'sem_resposta', rotulo: 'Não respondeu' },
  { valor: 'sem_interesse', rotulo: 'Sem interesse' },
  { valor: 'preco', rotulo: 'Preço' },
  { valor: 'fora_do_perfil', rotulo: 'Fora do perfil' },
  { valor: 'pediu_para_nao_contatar', rotulo: 'Pediu para não ser contatado' },
  { valor: 'outro', rotulo: 'Outro' },
];

export const PERIODOS_DO_LEAD: { valor: number; rotulo: string }[] = [
  { valor: 7, rotulo: 'Últimos 7 dias' },
  { valor: 30, rotulo: 'Últimos 30 dias' },
  { valor: 90, rotulo: 'Últimos 90 dias' },
  { valor: 0, rotulo: 'Todo o período' },
];

// O filtro de status que a tela abre: o que ainda pede trabalho da equipe.
export const STATUS_PADRAO: StatusDoLead[] = ['novo', 'em_contato'];

export function rotuloDoStatus(status: StatusDoLead): string {
  return STATUS_DO_LEAD.find((s) => s.valor === status)?.rotulo ?? status;
}

export function classeDoStatus(status: StatusDoLead): string {
  return STATUS_DO_LEAD.find((s) => s.valor === status)?.classe ?? 'otz-tag--neutra';
}

export function rotuloDoNicho(nicho: NichoDoLead): string {
  return NICHOS_DO_LEAD.find((n) => n.valor === nicho)?.rotulo ?? nicho;
}

export function rotuloDoVolume(volume: VolumeDoLead | null): string {
  return volume ? (VOLUMES_DO_LEAD.find((v) => v.valor === volume)?.rotulo ?? volume) : '—';
}

export function rotuloDoMotivo(motivo: MotivoDaPerda | null): string {
  return motivo ? (MOTIVOS_DA_PERDA.find((m) => m.valor === motivo)?.rotulo ?? motivo) : '';
}

const DDDS = new Set(
  '11 12 13 14 15 16 17 18 19 21 22 24 27 28 31 32 33 34 35 37 38 41 42 43 44 45 46 47 48 49 51 53 54 55 61 62 63 64 65 66 67 68 69 71 73 74 75 77 79 81 82 83 84 85 86 87 88 89 91 92 93 94 95 96 97 98 99'.split(' '),
);

// A mesma regra do servidor (NumeroDeWhatsapp): só dígitos, com ou sem 55, DDD brasileiro, celular de 9 dígitos começando em 9 ou fixo de 8 começando em 2 a 5. Vazio quando não vale.
export function normalizarWhatsapp(texto: string): string {
  const d = texto.replace(/\D/g, '');
  let nacional: string;
  if (d.length === 10 || d.length === 11) nacional = d;
  else if ((d.length === 12 || d.length === 13) && d.startsWith('55')) nacional = d.slice(2);
  else return '';
  if (!DDDS.has(nacional.slice(0, 2))) return '';
  const primeiro = nacional[2];
  const celular = nacional.length === 11 && primeiro === '9';
  const fixo = nacional.length === 10 && '2345'.includes(primeiro);
  return celular || fixo ? `55${nacional}` : '';
}

// "5542999999999" → "(42) 99999-9999"; sem o nono dígito → "(42) 9999-9999"; o que não tem esta forma sai como veio.
export function whatsappFormatado(numero: string): string {
  const d = /^55(\d{2})(\d{8,9})$/.exec(numero);
  if (!d) return numero;
  const [, ddd, resto] = d;
  return `(${ddd}) ${resto.slice(0, resto.length - 4)}-${resto.slice(-4)}`;
}

// "há 5 min", "há 3 h", "ontem", "há 4 dias" ou a data; tempo no futuro (relógio do navegador atrasado) conta como "agora".
export function quandoRelativo(iso: string, agora: Date): string {
  const momento = new Date(iso).getTime();
  if (Number.isNaN(momento)) return '';
  const minutos = Math.floor((agora.getTime() - momento) / 60_000);
  if (minutos < 1) return 'agora';
  if (minutos < 60) return `há ${minutos} min`;
  const horas = Math.floor(minutos / 60);
  if (horas < 24) return `há ${horas} h`;
  const dias = Math.floor(horas / 24);
  if (dias === 1) return 'ontem';
  if (dias < 30) return `há ${dias} dias`;
  return new Date(momento).toLocaleDateString('pt-BR', { timeZone: 'America/Sao_Paulo' });
}

// De onde o lead veio: a fonte da campanha, senão o nome da campanha, senão a página; "manual" é o cadastrado à mão.
export function origemDoLead(lead: LeadDoSite): string {
  if (lead.pagina === 'manual') return 'manual';
  return lead.campanha.fonte || lead.campanha.utm_campaign || lead.campanha.utm_source || lead.pagina;
}

export function notaCortada(nota: string | null, limite = 60): string {
  if (!nota) return '';
  const texto = [...nota.trim()];
  return texto.length <= limite ? texto.join('') : `${texto.slice(0, limite).join('').trimEnd()}…`;
}

// O que o servidor devolve em código vira frase para a equipe.
export function erroDosLeads(e: unknown): string {
  const status = e instanceof HttpErrorResponse ? e.status : 0;
  const detail = e instanceof HttpErrorResponse && typeof e.error?.detail === 'string' ? e.error.detail : '';
  if (status === 403 && detail === 'administrador') return 'Só o dono da equipe apaga um lead.';
  if (status === 403) return 'Só a equipe acessa esta tela.';
  if (status === 404) return 'Esse lead não existe mais (talvez já tenha sido apagado).';
  return mensagemErro(e, 'Não foi possível concluir. Tente de novo.');
}

@Injectable({ providedIn: 'root' })
export class LeadsService {
  private readonly http = inject(HttpClient);

  listar(filtro: FiltroDeLeads): Observable<ListaDeLeads> {
    let params = new HttpParams();
    if (filtro.status.length) params = params.set('status', filtro.status.join(','));
    if (filtro.nicho) params = params.set('nicho', filtro.nicho);
    if (filtro.dias > 0) params = params.set('dias', String(filtro.dias));
    if (filtro.busca.trim()) params = params.set('busca', filtro.busca.trim());
    if (filtro.pagina > 1) params = params.set('pagina', String(filtro.pagina));
    return this.http.get<ListaDeLeads>(ROTA, { params });
  }

  alterar(id: number, mudanca: AlteracaoDoLead): Observable<LeadDoSite> {
    return this.http.patch<LeadDoSite>(`${ROTA}/${id}`, mudanca);
  }

  // Só muda o status no servidor ("novo" vira "em contato"): o link já veio na lista e a tela o abre sem esperar esta chamada.
  abrirConversa(id: number): Observable<{ link_conversa: string; status: StatusDoLead }> {
    return this.http.post<{ link_conversa: string; status: StatusDoLead }>(`${ROTA}/${id}/abrir-conversa`, null);
  }

  cadastrar(lead: LeadNovoEntrada): Observable<LeadDoSite> {
    return this.http.post<LeadDoSite>(ROTA, lead);
  }

  apagar(id: number): Observable<void> {
    return this.http.delete<void>(`${ROTA}/${id}`);
  }
}

// O contador "novos" do item "Leads do site" do menu (a lista traz `novos` sem depender dos filtros). O Shell liga só para a equipe no ATENDIMENTO; falha de rede não derruba nem zera o número.
@Injectable({ providedIn: 'root' })
export class LeadsNovosService {
  private readonly leads = inject(LeadsService);

  // null: ainda não consultou (o menu não mostra contador).
  readonly total = signal<number | null>(null);
  readonly temNovos = computed(() => (this.total() ?? 0) > 0);

  private acompanhamento: Subscription | null = null;

  acompanhar(ativo: boolean): void {
    if (!ativo) {
      this.acompanhamento?.unsubscribe();
      this.acompanhamento = null;
      this.total.set(null);
      return;
    }
    if (this.acompanhamento) return;
    this.acompanhamento = timer(0, INTERVALO_LEADS_NOVOS_MS)
      .pipe(switchMap(() => this.consultar()))
      .subscribe((lista) => {
        if (lista && typeof lista.novos === 'number') this.total.set(lista.novos);
      });
  }

  // A tela chama depois de mudar um status ou apagar: o número do menu acompanha na hora.
  atualizar(novos: number): void {
    if (this.acompanhamento) this.total.set(novos);
  }

  private consultar(): Observable<ListaDeLeads | null> {
    return this.leads.listar({ status: ['novo'], nicho: '', dias: 0, busca: '', pagina: 1 }).pipe(
      catchError((e: unknown) => {
        // 401, 403 e 404 não passam com o tempo (sessão vencida, sem permissão, rota inexistente): para de consultar. Rede e 5xx tentam de novo no próximo intervalo.
        if (e instanceof HttpErrorResponse && [401, 403, 404].includes(e.status)) {
          this.acompanhamento?.unsubscribe();
          this.acompanhamento = null;
          this.total.set(null);
          return EMPTY;
        }
        return of(null);
      }),
    );
  }
}
