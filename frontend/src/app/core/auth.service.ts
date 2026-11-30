import { DOCUMENT, Injectable, InjectionToken, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Router } from '@angular/router';
import { Observable, ReplaySubject, finalize, map, of, share, tap, throwError } from 'rxjs';
import { LoginResposta, ModoDoAcesso, PasseResposta } from './api';
import { EuService } from './eu.service';

const CHAVE_TOKEN = 'assistente.token';
const CHAVE_EXPIRA = 'assistente.expira_em';
// Spec U5 lote 3, U6: o "ver como" guarda o acesso SÓ na sessionStorage da aba (nunca na localStorage, que é compartilhada com as outras abas): { token, cliente_id, modo, expira_em, tema }.
// É o que deixa o F5 e um endereço direto continuarem no acesso; o servidor segue conferindo validade e expiração a cada pedido. Acabado o acesso (Encerrar, 401 ou expiração) o token
// é apagado e fica só { encerrado, cliente_id, tema } (nada secreto), que a aba recarregada usa para mostrar "Acesso encerrado" no tema do cliente e o botão "Voltar à ficha".
const CHAVE_ACESSO = 'assistente.acesso';
// Quanto a aba espera a trava do acesso (tentativas de 500 ms). Se a navegação foi um "recarregar" a aba é a mesma e a trava antiga só está demorando a soltar: janela de 10 s. Nos outros casos
// (endereço aberto, "Duplicar aba") a janela é de 3 s. Nesse tempo a aba não faz pedido nenhum com o token (o interceptor espera o veredito)
const ESPERA_DA_TRAVA_MS = 500;
const TENTATIVAS_APOS_RECARREGAR = 20;
const TENTATIVAS_NORMAIS = 6;

// Sem Bearer e com o 401 tratado pela própria tela, como o login (auth.interceptor.ts).
export const URL_TROCAR_PASSE = '/api/auth/passe/trocar';
// /login?motivo=outro-painel: o /entrar não conseguiu trocar o passe, e o login diz isso.
export const MOTIVO_OUTRO_PAINEL = 'outro-painel';
// Spec 40, D1: /login?motivo=sessao&volta=<url>: a sessão venceu, e o login volta à tela de origem.
export const MOTIVO_SESSAO = 'sessao';
// /login?motivo=renovar: o aviso de 2 min antes do fim levou ao login com a sessão ainda valendo.
export const MOTIVO_RENOVAR = 'renovar';

// Quanto antes do expira_em o painel avisa que a sessão vai acabar.
export const AVISO_ANTES_MS = 2 * 60 * 1000;
const MAIOR_ESPERA_MS = 2_147_483_647;

// Spec 40, D1: o login só volta para uma rota interna do painel. Barra dupla, esquema (http:, javascript:),
// barra invertida e caracteres de controle (que o navegador descarta e transformam "/\t/x" em "//x")
// são recusados, assim como o próprio login (laço).
export function voltaInterna(url: string | null | undefined): string | null {
  if (typeof url !== 'string' || !url.startsWith('/') || url.startsWith('//')) return null;
  // eslint-disable-next-line no-control-regex
  if (/[\\\u0000-\u001f\u007f]/.test(url)) return null;
  if (/^\/(?:login|entrar)(?:[/?#]|$)/.test(url)) return null;
  return url;
}

// Sai deste painel para o outro (outra origem), na mesma aba. Token para os testes trocarem o
// navegador: o location.assign do jsdom não navega nem pode ser espionado.
export const NAVEGAR_PARA_FORA = new InjectionToken<(url: string) => void>('NAVEGAR_PARA_FORA', {
  providedIn: 'root',
  factory: () => {
    const documento = inject(DOCUMENT);
    return (url: string) => documento.location.assign(url);
  },
});

interface Sessao {
  token: string;
  // NaN quando o expira_em não veio ou não é data: aí só o 401 do backend encerra a sessão.
  expiraEm: number;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly euService = inject(EuService);

  // U6: o acesso guardado na sessionStorage desta aba (ou o que ficou dele depois de encerrado); null se a aba não nasceu como "ver como"
  private readonly guardado = lerAcessoGuardado();
  private readonly _sessao = signal<Sessao | null>(
    this.guardado ? sessaoDoAcesso(this.guardado) : lerSessaoValida(),
  );
  // Spec 40, D1: verdadeiro nos 2 min finais da sessão (o Shell mostra o aviso).
  readonly vaiExpirar = signal(false);
  private temporizadores: ReturnType<typeof setTimeout>[] = [];

  constructor() {
    if (this.guardado) {
      const sessao = this._sessao();
      if (sessao) {
        // F5 ou endereço direto dentro do acesso: segue valendo até expirar ou encerrar
        this.travarAba(sessao.token);
      } else {
        // O token venceu (ou já tinha sido encerrado) antes de recarregar: a aba mostra o acesso encerrado
        this.registro = { ...this.registro, encerrado: true };
        this.persistirAcesso();
      }
    }
    this.agendarAvisos();
  }

  token(): string | null {
    return this.autenticado() ? this._sessao()!.token : null;
  }

  // Função e não computed: o relógio não é um signal, e um token que vence com o painel
  // aberto tem que deixar de valer na próxima leitura (guard, interceptor).
  autenticado(): boolean {
    const sessao = this._sessao();
    return sessao !== null && !expirou(sessao.expiraEm);
  }

  // Spec X: o login é sempre com usuário e senha (o dono também); sem usuário o servidor dá 401.
  login(senha: string, usuario = ''): Observable<LoginResposta> {
    const comUsuario = !!usuario.trim();
    const corpo = comUsuario ? { usuario: usuario.trim(), senha } : { senha };
    return this.http
      .post<LoginResposta>('/api/auth/login', corpo)
      .pipe(tap((r) => this.gravar(r, !comUsuario)));
  }

  // Spec 13: o usuário troca a própria senha; a resposta é uma sessão nova (as outras caem).
  trocarSenha(senhaAtual: string, senhaNova: string): Observable<LoginResposta> {
    return this.http
      .post<LoginResposta>('/api/auth/senha', { senha_atual: senhaAtual, senha_nova: senhaNova })
      .pipe(tap((r) => this.gravar(r, false)));
  }

  // Spec 09: troca o passe vindo do outro painel por uma sessão desta instalação, gravada pelo
  // mesmo caminho do login.
  trocarPasse(passe: string): Observable<LoginResposta> {
    return this.http
      .post<LoginResposta>(URL_TROCAR_PASSE, { passe })
      .pipe(tap((r) => this.gravar(r, true)));
  }

  // Spec C, C2 (D5): abrir o link de verificação do e-mail cria a conta com a senha escolhida aqui e devolve a sessão, gravada pelo mesmo caminho do login.
  verificarEmail(
    token: string,
    senha: string,
    aceites: { documento: string; versao: string }[],
  ): Observable<LoginResposta> {
    return this.http
      .post<LoginResposta>('/api/conta/verificar', { token, senha, aceites })
      .pipe(tap((r) => this.gravar(r, false)));
  }

  // Spec E: abrir o link do convite da Equipe grava a senha escolhida aqui e já devolve a sessão, gravada pelo mesmo caminho do login (a pessoa cai no painel).
  aceitarConvite(token: string, senha: string): Observable<LoginResposta> {
    return this.http
      .post<LoginResposta>('/api/conta/convite/aceitar', { token, senha })
      .pipe(tap((r) => this.gravar(r, false)));
  }

  // Spec C, C4 (D7): o código de troca do retorno do Google vira a sessão (a mesma gravação do login). Sem aceites na primeira volta; um usuário novo recebe 409 aceite_pendente
  // com os documentos e repete a troca com os aceites.
  trocarCodigoDoGoogle(codigo: string, aceites?: { documento: string; versao: string }[]): Observable<LoginResposta> {
    const corpo = aceites ? { codigo, aceites } : { codigo };
    return this.http.post<LoginResposta>('/api/conta/google/trocar', corpo).pipe(tap((r) => this.gravar(r, false)));
  }

  // Spec 41 D5: troca o token por um novo (mesmo dono, mesmo teto de 7 dias desde o login), sem sair da tela.
  // Não mexe nas permissões: a sessão é a mesma.
  renovar(): Observable<LoginResposta> {
    // O acesso da equipe não se renova (e nunca vai ao localStorage)
    if (this.emAcesso) return throwError(() => new Error('Acesso não se renova'));
    // Uma renovação por vez: quem chama durante uma em curso reaproveita a mesma requisição
    if (this.renovacao) return this.renovacao;
    this.renovando.set(true);
    const pedido = this.http.post<LoginResposta>('/api/auth/renovar', {}).pipe(
      map((r) => {
        // Resposta malformada é falha: nada vai para o localStorage nem para a sessão
        if (!r || typeof r.token !== 'string' || !r.token.trim() || typeof r.expira_em !== 'string' ||
          Number.isNaN(Date.parse(r.expira_em))) {
          throw new Error('Resposta de renovação inválida');
        }
        return r;
      }),
      tap((r) => {
        localStorage.setItem(CHAVE_TOKEN, r.token);
        localStorage.setItem(CHAVE_EXPIRA, r.expira_em);
        this._sessao.set({ token: r.token, expiraEm: Date.parse(r.expira_em) });
        // Reagenda os avisos e esconde o aviso (pararAvisos zera vaiExpirar)
        this.agendarAvisos();
      }),
      finalize(() => {
        this.renovacao = null;
        this.renovando.set(false);
      }),
      share(),
    );
    this.renovacao = pedido;
    return pedido;
  }

  readonly renovando = signal(false);
  private renovacao: Observable<LoginResposta> | null = null;

  // Spec Suporte, S3 (D8) e spec U5 lote 3, U6: a aba do "ver como" guarda o acesso só na sessionStorage dela (CHAVE_ACESSO) e não mexe na sessão da equipe guardada pelas outras abas
  // na localStorage. Quando o acesso acaba (o tempo, o 401 ou "Encerrar"), o painel dela para de pedir dados.
  // Signal, para o que depende de "estou no ver como" (topo, menu) reagir
  private readonly _emAcesso = signal(this.guardado !== null);
  private get emAcesso(): boolean {
    return this._emAcesso();
  }
  private set emAcesso(v: boolean) {
    this._emAcesso.set(v);
  }
  private conferencia: ReplaySubject<void> | null = null;
  // A aba que nasceu como acesso e não tem mais token (encerrado, vencido ou duplicada) mostra "Acesso encerrado"
  readonly acessoEncerrado = signal(this.guardado !== null && this._sessao() === null);
  // O que a aba sabe do acesso além do token (a tela de encerrado e o "Voltar à ficha" usam)
  private registro: RegistroDoAcesso = {
    clienteId: this.guardado?.clienteId ?? null,
    modo: this.guardado?.modo ?? null,
    expiraEm: this.guardado?.expiraEm ?? null,
    tema: this.guardado?.tema ?? null,
    encerrado: this.guardado ? this._sessao() === null : false,
  };
  readonly clienteDoAcesso = signal<number | null>(this.guardado?.clienteId ?? null);
  readonly temaDoAcesso = signal<string | null>(this.guardado?.tema ?? null);
  private soltarTrava: (() => void) | null = null;

  emModoAcesso(): boolean {
    return this._emAcesso();
  }

  // Enquanto a aba não sabe se é a dona do acesso (trava), o interceptor segura os pedidos; sem conferência em curso responde na hora
  aguardarConferencia(): Observable<void> {
    return this.conferencia ? this.conferencia.asObservable() : of(undefined);
  }

  // O token vem do fragmento da URL (a página /acesso o apaga do endereço antes de chamar isto). Nunca vai para a URL nem para a localStorage; fica na memória e na sessionStorage desta aba.
  entrarComAcesso(token: string, contexto: { clienteId?: number | null; modo?: ModoDoAcesso | null; expiraEm?: string | null } = {}): void {
    this.emAcesso = true;
    this.acessoEncerrado.set(false);
    this.euService.limpar();
    const expiraEm = contexto.expiraEm ? Date.parse(contexto.expiraEm) : NaN;
    this._sessao.set({ token, expiraEm: Number.isNaN(expiraEm) ? expiraDoJwt(token) : expiraEm });
    this.registro = {
      clienteId: contexto.clienteId ?? this.registro.clienteId,
      modo: contexto.modo ?? this.registro.modo,
      expiraEm: contexto.expiraEm ?? this.registro.expiraEm,
      tema: this.registro.tema,
      encerrado: false,
    };
    this.clienteDoAcesso.set(this.registro.clienteId);
    this.persistirAcesso();
    this.agendarAvisos();
    this.travarAba(token);
  }

  // O acesso acabou: sem token, sem avisos e sem mais pedidos (o interceptor os recusa); a sessão da equipe, guardada pelas outras abas, fica como está.
  encerrarAcesso(): void {
    if (!this.emAcesso) return;
    this.pararAvisos();
    this._sessao.set(null);
    this.euService.limpar();
    this.acessoEncerrado.set(true);
    this.soltarDaAba();
    this.registro = { ...this.registro, encerrado: true };
    this.persistirAcesso();
  }

  // O "Passar a editar" troca o token pelo do acesso novo (mesmo caminho: memória e a sessionStorage desta aba).
  trocarTokenDeAcesso(token: string, contexto: { modo?: ModoDoAcesso | null; expiraEm?: string | null } = {}): void {
    if (!this.emAcesso) return;
    this.entrarComAcesso(token, contexto);
  }

  // A faixa leu o acesso no servidor (GET /api/equipe/acesso-atual): guarda o cliente, o modo e a hora para o F5 e para a tela de encerrado.
  registrarAcessoLido(clienteId: number, modo: ModoDoAcesso, expiraEm: string): void {
    if (!this.emAcesso) return;
    this.registro = { ...this.registro, clienteId, modo, expiraEm };
    this.clienteDoAcesso.set(clienteId);
    this.persistirAcesso();
  }

  // O tema do cliente (o do painel dele) vai junto, para a tela de encerrado nascer com ele sem pedir nada ao servidor.
  guardarTemaDoAcesso(tema: string): void {
    if (!this.emAcesso) return;
    this.registro = { ...this.registro, tema };
    this.temaDoAcesso.set(tema);
    this.persistirAcesso();
  }

  // "Voltar à ficha do cliente": apaga o que a aba guardava do acesso (o token já se foi) e deixa a aba voltar a ser um painel comum.
  esquecerAcesso(): void {
    this.emAcesso = false;
    this.soltarDaAba();
    this.registro = { clienteId: null, modo: null, expiraEm: null, tema: null, encerrado: false };
    this.clienteDoAcesso.set(null);
    this.temaDoAcesso.set(null);
    gravarAcessoGuardado(null);
  }

  private persistirAcesso(): void {
    const sessao = this._sessao();
    const r = this.registro;
    gravarAcessoGuardado(
      sessao && !r.encerrado
        ? { token: sessao.token, cliente_id: r.clienteId, modo: r.modo, expira_em: r.expiraEm, tema: r.tema }
        : { encerrado: true, cliente_id: r.clienteId, tema: r.tema },
    );
  }

  // Uma aba por acesso: "Duplicar aba" copia a sessionStorage, então a aba que guarda o acesso segura uma trava (Web Locks) com o id dele; a cópia, que não consegue a trava, descarta o que
  // herdou (sem fechar o acesso no servidor, que é da aba original) e mostra "Acesso encerrado". Sem Web Locks no navegador, vale o que a sessionStorage já dá (uma aba só).
  private travarAba(token: string): void {
    this.soltarDaAba();
    const locks = typeof navigator === 'undefined' ? undefined : navigator.locks;
    if (!locks || typeof locks.request !== 'function') return;
    const nome = 'acesso-' + idDoAcesso(token);
    const conf = new ReplaySubject<void>(1);
    this.conferencia = conf;
    const concluir = (): void => {
      conf.next();
      conf.complete();
      if (this.conferencia === conf) this.conferencia = null;
    };
    const tentar = (restantes: number): void => {
      let soltar: () => void = () => undefined;
      const segurando = new Promise<void>((r) => (soltar = r));
      locks
        .request(nome, { ifAvailable: true }, async (trava) => {
          // O acesso mudou ou acabou enquanto se esperava a trava: não há o que segurar
          if (this._sessao()?.token !== token) return concluir();
          if (!trava) {
            if (restantes > 0) setTimeout(() => tentar(restantes - 1), ESPERA_DA_TRAVA_MS);
            else {
              this.descartarHerdado(token);
              concluir();
            }
            return;
          }
          this.soltarTrava = soltar;
          concluir();
          await segurando;
        })
        .catch(() => concluir());
    };
    tentar(recarregou() ? TENTATIVAS_APOS_RECARREGAR : TENTATIVAS_NORMAIS);
  }

  private soltarDaAba(): void {
    this.soltarTrava?.();
    this.soltarTrava = null;
  }

  private descartarHerdado(token: string): void {
    if (this._sessao()?.token !== token) return;
    this.pararAvisos();
    this._sessao.set(null);
    this.euService.limpar();
    this.acessoEncerrado.set(true);
    this.registro = { ...this.registro, encerrado: true };
    this.persistirAcesso();
  }

  // Spec 09: pede ao backend desta instalação a URL do outro painel, com o passe de 60 s.
  pedirPasse(): Observable<PasseResposta> {
    return this.http.post<PasseResposta>('/api/auth/passe', {});
  }

  // master: a sessão é do administrador (login sem usuário ou passe), que pode tudo.
  private gravar(r: LoginResposta, master: boolean): void {
    localStorage.setItem(CHAVE_TOKEN, r.token);
    localStorage.setItem(CHAVE_EXPIRA, r.expira_em);
    this._sessao.set({ token: r.token, expiraEm: Date.parse(r.expira_em) });
    this.agendarAvisos();
    // Spec 13: o usuário do painel tem as permissões no /api/eu, que chega logo depois; o guard das
    // telas espera por ele antes de decidir a primeira tela.
    if (master) {
      this.euService.definirMaster();
      return;
    }
    this.euService.limpar();
    this.euService.carregar().subscribe();
  }

  // Aviso 2 min antes do expira_em e, no fim, o mesmo caminho do 401: login com o motivo e a tela de origem.
  // "Continuar conectado" renova a sessão (renovar); se a renovação falhar, leva ao login (Shell.continuarConectado).
  private agendarAvisos(): void {
    this.pararAvisos();
    const sessao = this._sessao();
    if (!sessao || Number.isNaN(sessao.expiraEm)) return;
    const esperar = (ms: number, acao: () => void) => {
      const t = setTimeout(
        () => (ms > MAIOR_ESPERA_MS ? this.agendarAvisos() : acao()),
        Math.min(Math.max(ms, 0), MAIOR_ESPERA_MS),
      );
      this.temporizadores.push(t);
    };
    const restante = sessao.expiraEm - Date.now();
    if (restante <= AVISO_ANTES_MS) this.vaiExpirar.set(true);
    else esperar(restante - AVISO_ANTES_MS, () => this.vaiExpirar.set(true));
    esperar(restante, () => this.expirar());
  }

  private pararAvisos(): void {
    for (const t of this.temporizadores) clearTimeout(t);
    this.temporizadores = [];
    this.vaiExpirar.set(false);
  }

  // A sessão venceu com o painel aberto.
  private expirar(): void {
    if (!this._sessao()) return;
    if (this.emAcesso) {
      this.encerrarAcesso();
      return;
    }
    const volta = voltaInterna(this.router.url);
    // Outra aba pode ter entrado de novo e gravado um token novo: esse não é apagado
    if (this.tokenGravado() === this._sessao()?.token) {
      this.limpar();
    } else {
      this.pararAvisos();
      this._sessao.set(null);
      this.euService.limpar();
    }
    void this.router.navigate(['/login'], {
      queryParams: { motivo: MOTIVO_SESSAO, ...(volta ? { volta } : {}) },
    });
  }

  private tokenGravado(): string | null {
    try {
      return localStorage.getItem(CHAVE_TOKEN);
    } catch {
      return null;
    }
  }

  limpar(): void {
    this.pararAvisos();
    if (this.emAcesso) {
      // Sair da aba do "ver como": só a memória e a sessionStorage desta aba; a sessão da equipe, guardada pelas outras abas, fica
      this.esquecerAcesso();
      this._sessao.set(null);
      this.euService.limpar();
      return;
    }
    try {
      localStorage.removeItem(CHAVE_TOKEN);
      localStorage.removeItem(CHAVE_EXPIRA);
      // Spec U5, U22: a paleta guardada da equipe sai junto com a sessão
      localStorage.removeItem('assistente.tema-da-equipe');
    } catch {
      // Sem armazenamento: a sessão some só desta aba.
    }
    this._sessao.set(null);
    this.euService.limpar();
  }

  sair(): void {
    if (this.emAcesso) {
      // Spec U5 lote 3, U8: no "ver como" sair é encerrar o acesso, no servidor primeiro (a auditoria registra o encerramento), e só então a aba mostra "Acesso encerrado".
      // Falhando o pedido, o acesso ainda vence sozinho e a aba encerra do mesmo jeito.
      if (!this._sessao()) {
        this.encerrarAcesso();
        return;
      }
      this.http
        .delete<void>('/api/equipe/acesso-atual')
        .pipe(finalize(() => this.encerrarAcesso()))
        .subscribe({ error: () => undefined });
      return;
    }
    this.limpar();
    void this.router.navigate(['/login']);
  }
}

interface RegistroDoAcesso {
  clienteId: number | null;
  modo: ModoDoAcesso | null;
  expiraEm: string | null;
  tema: string | null;
  encerrado: boolean;
}

interface AcessoGuardado {
  token: string | null;
  clienteId: number | null;
  modo: ModoDoAcesso | null;
  expiraEm: string | null;
  tema: string | null;
}

// A sessionStorage da aba; o que não se lê como acesso (JSON quebrado, token que não é texto) é apagado e a aba segue como painel comum.
function lerAcessoGuardado(): AcessoGuardado | null {
  try {
    const bruto = sessionStorage.getItem(CHAVE_ACESSO);
    if (!bruto) return null;
    const o = JSON.parse(bruto) as Record<string, unknown> | null;
    if (!o || typeof o !== 'object' || Array.isArray(o)) throw new Error('acesso ilegível');
    const token = typeof o['token'] === 'string' && o['token'].trim() ? o['token'] : null;
    if (!token && o['encerrado'] !== true) throw new Error('acesso sem token');
    const clienteId = typeof o['cliente_id'] === 'number' && Number.isSafeInteger(o['cliente_id']) && o['cliente_id'] > 0 ? o['cliente_id'] : null;
    const modo = o['modo'] === 'ver' || o['modo'] === 'editar' ? o['modo'] : null;
    return {
      token,
      clienteId,
      modo,
      expiraEm: typeof o['expira_em'] === 'string' ? o['expira_em'] : null,
      tema: typeof o['tema'] === 'string' ? o['tema'] : null,
    };
  } catch {
    try {
      sessionStorage.removeItem(CHAVE_ACESSO);
    } catch {
      // Sem armazenamento: só a memória decide
    }
    return null;
  }
}

function gravarAcessoGuardado(valor: Record<string, unknown> | null): void {
  try {
    if (valor) sessionStorage.setItem(CHAVE_ACESSO, JSON.stringify(valor));
    else sessionStorage.removeItem(CHAVE_ACESSO);
  } catch {
    // Sem armazenamento: só a memória decide (o F5 encerra o acesso)
  }
}

// Token guardado e ainda dentro da validade; vencido ou sem token: sem sessão (a aba mostra "Acesso encerrado")
function sessaoDoAcesso(g: AcessoGuardado): Sessao | null {
  if (!g.token) return null;
  const doJwt = expiraDoJwt(g.token);
  const guardada = g.expiraEm ? Date.parse(g.expiraEm) : NaN;
  const expiraEm = Number.isNaN(doJwt) ? guardada : doJwt;
  return expirou(expiraEm) ? null : { token: g.token, expiraEm };
}

// O id do acesso (claim acs do JWT) nomeia a trava da aba; sem ele (token ilegível), o fim do token.
// A navegação que criou esta página foi um "recarregar" (F5): a aba é a mesma de antes. "Duplicar aba" e endereço aberto não são.
function recarregou(): boolean {
  try {
    const nav = performance.getEntriesByType('navigation')[0] as PerformanceNavigationTiming | undefined;
    return nav?.type === 'reload';
  } catch {
    return false;
  }
}

function idDoAcesso(token: string): string {
  const meio = token.split('.')[1];
  try {
    const acs = (JSON.parse(atob((meio ?? '').replace(/-/g, '+').replace(/_/g, '/'))) as { acs?: unknown } | null)?.acs;
    if (typeof acs === 'number' || typeof acs === 'string') return String(acs);
  } catch {
    // cai no fim do token
  }
  return token.slice(-24);
}

// O painel só lê o exp (segundos) do JWT; a assinatura é do servidor. Ilegível: NaN, e só o 401 encerra o acesso.
function expiraDoJwt(token: string): number {
  const meio = token.split('.')[1];
  if (!meio) return NaN;
  try {
    const exp = (JSON.parse(atob(meio.replace(/-/g, '+').replace(/_/g, '/'))) as { exp?: unknown } | null)?.exp;
    return typeof exp === 'number' ? exp * 1000 : NaN;
  } catch {
    return NaN;
  }
}

function expirou(expiraEm: number): boolean {
  return !Number.isNaN(expiraEm) && expiraEm <= Date.now();
}

// Token já expirado nem chega a ser enviado: evita um 401 certo na primeira chamada.
function lerSessaoValida(): Sessao | null {
  const token = localStorage.getItem(CHAVE_TOKEN);
  if (!token) return null;
  const expira = localStorage.getItem(CHAVE_EXPIRA);
  const expiraEm = expira ? Date.parse(expira) : NaN;
  if (expirou(expiraEm)) {
    localStorage.removeItem(CHAVE_TOKEN);
    localStorage.removeItem(CHAVE_EXPIRA);
    return null;
  }
  return { token, expiraEm };
}
