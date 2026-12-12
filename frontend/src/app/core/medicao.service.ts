import { DOCUMENT, Injectable, computed, inject, signal } from '@angular/core';
import { ConfigDaMedicao } from './api';

export type EventoDoCadastro = 'cadastro_criado' | 'email_confirmado';
export type Origem = Record<string, string>;
type Escolha = 'aceitar' | 'recusar';

// Spec medicao-do-cadastro: eventos do cadastro no Umami (sem cookies) e no pixel da Meta (só depois do "Aceitar").
// Tudo atrás de GET /api/conta/config (bloco `medicao`, ausente com as duas ferramentas desligadas): desligado, nenhum script é carregado, nenhuma requisição sai e nada é guardado.
export const CHAVE_DA_ORIGEM = 'dr-origem-do-cadastro';
export const CHAVE_DO_CONSENTIMENTO = 'dr-consentimento-meta';
export const VALIDADE_DA_ORIGEM_MS = 7 * 24 * 60 * 60 * 1000;
const LIMITE_DO_VALOR = 60;
const DIGITOS_DE_TELEFONE = 7;
const PARAMETROS_DE_ORIGEM = ['utm_source', 'utm_medium', 'utm_campaign', 'utm_content', 'utm_term', 'fbclid', 'gclid', 'origem', 'ref'];
// Só letras, dígitos e separadores de campanha: sem @ nem qualquer coisa que pareça e-mail, telefone ou endereço
const VALOR_SEGURO = /^[\p{L}\p{N}_.\-: ]+$/u;
const EVENTOS_DA_META: Record<EventoDoCadastro, { padrao: boolean; nome: string }> = {
  cadastro_criado: { padrao: true, nome: 'CompleteRegistration' },
  email_confirmado: { padrao: false, nome: 'email_confirmado' },
};
const URL_DO_PIXEL = 'https://connect.facebook.net/pt_BR/fbevents.js';

interface JanelaDaMedicao {
  umami?: { track: (evento: string, dados?: Origem) => void };
  fbq?: ((...args: unknown[]) => void) & { callMethod?: (...a: unknown[]) => void; queue?: unknown[]; loaded?: boolean; version?: string; push?: unknown };
  _fbq?: unknown;
}

/** Um valor de campanha só entra se for curto e sem cara de dado pessoal; o resto é descartado. */
export function valorSeguro(bruto: string | null | undefined): string | null {
  const v = (bruto ?? '').trim().slice(0, LIMITE_DO_VALOR);
  // 7 ou mais dígitos no total parecem telefone (ou documento), com ou sem espaço, hífen, ponto, parênteses e +
  if ((v.match(/\d/g) ?? []).length >= DIGITOS_DE_TELEFONE) return null;
  return v && VALOR_SEGURO.test(v) ? v : null;
}

/**
 * A origem do acesso para os eventos, a partir dos parâmetros que o site repassa (utm_*, fbclid, gclid, origem, ref). Mesma regra do site: fonte = utm_source; sem ela,
 * fbclid = meta, gclid = google, o domínio de `ref` ou "direto". Os identificadores de clique (fbclid, gclid) nunca viram valor: só dizem a fonte.
 */
export function origemDaBusca(busca: string): Origem {
  const q = new URLSearchParams(busca);
  const fonte =
    valorSeguro(q.get('utm_source')) ?? (q.get('fbclid') ? 'meta' : null) ?? (q.get('gclid') ? 'google' : null) ?? valorSeguro(q.get('ref')) ?? 'direto';
  const origem: Origem = { fonte };
  const meio = valorSeguro(q.get('utm_medium'));
  const campanha = valorSeguro(q.get('utm_campaign'));
  const local = valorSeguro(q.get('origem'));
  if (meio) origem['meio'] = meio;
  if (campanha) origem['campanha'] = campanha;
  if (local) origem['local'] = local;
  return origem;
}

@Injectable({ providedIn: 'root' })
export class MedicaoService {
  private readonly documento = inject(DOCUMENT);
  private readonly config = signal<ConfigDaMedicao | null | undefined>(undefined);
  private readonly escolha = signal<Escolha | null>(this.lerEscolha());
  private readonly aguardando: EventoDoCadastro[] = [];
  private readonly disparados: EventoDoCadastro[] = [];
  private origemDaVisita: Origem | null = null;
  private umamiCarregado: Promise<void> | null = null;
  private pixelCarregado = false;

  /** O aviso de cookies só existe com o pixel ligado e sem escolha feita. */
  readonly avisoVisivel = computed(() => !!this.config()?.meta_pixel && this.escolha() === null);

  /** Chamado com a resposta de GET /api/conta/config (sem o bloco, tudo fica desligado). */
  configurar(config: ConfigDaMedicao | null | undefined): void {
    const ativa = config && (config.umami || config.meta_pixel) ? config : null;
    this.config.set(ativa);
    if (ativa?.meta_pixel && this.escolha() === 'aceitar') this.carregarPixel(ativa.meta_pixel.id);
    for (const evento of this.aguardando.splice(0)) this.registrar(evento);
  }

  /** Lê a origem da URL da tela de cadastro (só em memória; nada é guardado aqui). */
  capturarOrigem(): void {
    this.origemDaVisita = origemDaBusca(this.documento.location.search);
    this.limparABarra();
  }

  // Tira da barra de endereço só os parâmetros da origem (a origem já está em memória), para o pixel e o Umami não levarem utm_*, fbclid e gclid na URL; o resto da query fica
  private limparABarra(): void {
    const janela = this.janela();
    const url = new URL(this.documento.location.href);
    let mudou = false;
    for (const nome of PARAMETROS_DE_ORIGEM) {
      if (!url.searchParams.has(nome)) continue;
      url.searchParams.delete(nome);
      mudou = true;
    }
    if (!mudou || !janela) return;
    janela.history.replaceState(janela.history.state, '', url.pathname + url.search + url.hash);
  }

  registrar(evento: EventoDoCadastro): void {
    const config = this.config();
    if (config === undefined) {
      this.aguardando.push(evento);
      return;
    }
    if (!config) return;
    const origem = this.origemDoEvento(evento);
    this.disparados.push(evento);
    if (config.umami) this.enviarAoUmami(config.umami, evento, origem);
    if (config.meta_pixel && this.escolha() === 'aceitar') {
      this.carregarPixel(config.meta_pixel.id);
      this.enviarAoPixel(evento, origem);
    }
  }

  /** "Aceitar" ou "Recusar" no aviso de cookies; só o "Aceitar" carrega o pixel (e repete os eventos já ocorridos nesta visita). */
  escolher(valor: Escolha): void {
    this.escolha.set(valor);
    try {
      this.janela()?.localStorage.setItem(CHAVE_DO_CONSENTIMENTO, valor);
    } catch {
      /* armazenamento bloqueado: vale só nesta visita */
    }
    const pixel = this.config()?.meta_pixel;
    if (valor !== 'aceitar' || !pixel) return;
    this.carregarPixel(pixel.id);
    for (const evento of this.disparados) this.enviarAoPixel(evento, this.origemDoEvento(evento));
  }

  // O cadastro leva a origem da URL e a guarda (por até 7 dias) para a confirmação do e-mail, que abre noutra aba ou aparelho; sem o que guardar, a origem é "desconhecida"
  private origemDoEvento(evento: EventoDoCadastro): Origem {
    if (evento === 'cadastro_criado') {
      const origem = this.origemDaVisita ?? origemDaBusca(this.documento.location.search);
      this.guardarOrigem(origem);
      return origem;
    }
    const guardada = this.lerOrigem();
    this.apagarOrigem();
    return guardada ?? { fonte: 'desconhecida' };
  }

  private enviarAoUmami(umami: { script_url: string; website_id: string }, evento: EventoDoCadastro, origem: Origem): void {
    const w = this.janela() as (Window & JanelaDaMedicao) | null;
    if (!w) return;
    if (!this.umamiCarregado) {
      this.umamiCarregado = new Promise<void>((resolve) => {
        if (w.umami) return resolve();
        const s = this.documento.createElement('script');
        s.defer = true;
        s.src = umami.script_url;
        s.setAttribute('data-website-id', umami.website_id);
        // Sem visita automática: o site já conta as páginas; o painel só manda os eventos do cadastro
        s.setAttribute('data-auto-track', 'false');
        // Se algum dia houver visita automática, a query e o fragmento (token, origem) nunca vão junto
        s.setAttribute('data-exclude-search', 'true');
        s.setAttribute('data-exclude-hash', 'true');
        s.addEventListener('load', () => resolve());
        s.addEventListener('error', () => resolve());
        this.documento.head.appendChild(s);
      });
    }
    void this.umamiCarregado.then(() => {
      try {
        w.umami?.track(evento, origem);
      } catch {
        /* a medição nunca quebra a tela */
      }
    });
  }

  private enviarAoPixel(evento: EventoDoCadastro, origem: Origem): void {
    const w = this.janela() as (Window & JanelaDaMedicao) | null;
    const regra = EVENTOS_DA_META[evento];
    try {
      w?.fbq?.(regra.padrao ? 'track' : 'trackCustom', regra.nome, origem);
    } catch {
      /* a medição nunca quebra a tela */
    }
  }

  private carregarPixel(id: string): void {
    const w = this.janela() as (Window & JanelaDaMedicao) | null;
    if (!w || this.pixelCarregado || w.fbq) return;
    this.pixelCarregado = true;
    const fbq = function (...args: unknown[]) {
      if (fbq.callMethod) fbq.callMethod(...args);
      else fbq.queue?.push(args);
    } as NonNullable<JanelaDaMedicao['fbq']>;
    fbq.queue = [];
    fbq.loaded = true;
    fbq.version = '2.0';
    fbq.push = fbq;
    w.fbq = fbq;
    w._fbq = fbq;
    const s = this.documento.createElement('script');
    s.async = true;
    s.src = URL_DO_PIXEL;
    this.documento.head.appendChild(s);
    fbq('init', id);
    fbq('track', 'PageView');
  }

  private janela(): Window | null {
    return this.documento.defaultView;
  }

  private lerEscolha(): Escolha | null {
    try {
      const v = this.documento.defaultView?.localStorage.getItem(CHAVE_DO_CONSENTIMENTO);
      return v === 'aceitar' || v === 'recusar' ? v : null;
    } catch {
      return null;
    }
  }

  private guardarOrigem(origem: Origem): void {
    try {
      this.janela()?.localStorage.setItem(CHAVE_DA_ORIGEM, JSON.stringify({ origem, em: Date.now() }));
    } catch {
      /* sem armazenamento, a confirmação diz "desconhecida" */
    }
  }

  private lerOrigem(): Origem | null {
    try {
      const bruto = this.janela()?.localStorage.getItem(CHAVE_DA_ORIGEM);
      if (!bruto) return null;
      const { origem, em } = JSON.parse(bruto) as { origem?: Origem; em?: number };
      if (!origem || typeof em !== 'number' || Date.now() - em > VALIDADE_DA_ORIGEM_MS) return null;
      // Relê pelo mesmo filtro: nada além da lista de campos e dos valores seguros volta do armazenamento
      const limpa: Origem = {};
      for (const campo of ['fonte', 'meio', 'campanha', 'local']) {
        const v = valorSeguro(origem[campo]);
        if (v) limpa[campo] = v;
      }
      return limpa['fonte'] ? limpa : null;
    } catch {
      return null;
    }
  }

  private apagarOrigem(): void {
    try {
      this.janela()?.localStorage.removeItem(CHAVE_DA_ORIGEM);
    } catch {
      /* nada a apagar */
    }
  }
}
