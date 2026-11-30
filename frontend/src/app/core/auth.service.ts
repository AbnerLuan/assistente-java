import { DOCUMENT, Injectable, InjectionToken, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Router } from '@angular/router';
import { Observable, finalize, map, share, tap, throwError } from 'rxjs';
import { LoginResposta, PasseResposta } from './api';
import { EuService } from './eu.service';

const CHAVE_TOKEN = 'assistente.token';
const CHAVE_EXPIRA = 'assistente.expira_em';
// Spec Suporte, S3: marca (só uma marca, nunca o token) de que esta aba nasceu como "ver como". Com ela, um F5 não cai na sessão do membro guardada no localStorage:
// a aba mostra "Acesso encerrado" (o token só existia na memória).
const CHAVE_ABA_DE_ACESSO = 'assistente.aba_de_acesso';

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

  private readonly _sessao = signal<Sessao | null>(abaDeAcesso() ? null : lerSessaoValida());
  // Spec 40, D1: verdadeiro nos 2 min finais da sessão (o Shell mostra o aviso).
  readonly vaiExpirar = signal(false);
  private temporizadores: ReturnType<typeof setTimeout>[] = [];

  constructor() {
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

  // Spec Suporte, S3 (D8): a aba do "ver como" guarda o token de acesso só em memória (nunca em localStorage nem sessionStorage) e não mexe na sessão
  // da equipe guardada pela outra aba. Quando o acesso acaba (o tempo ou o 401), o painel dela para de pedir dados.
  private emAcesso = abaDeAcesso();
  // A aba que nasceu como acesso e perdeu o token (recarregada) já começa encerrada
  readonly acessoEncerrado = signal(abaDeAcesso());

  emModoAcesso(): boolean {
    return this.emAcesso;
  }

  // O token vem do fragmento da URL (a página /acesso o apaga do endereço antes de chamar isto). Nada é gravado.
  entrarComAcesso(token: string): void {
    this.emAcesso = true;
    marcarAbaDeAcesso(true);
    this.acessoEncerrado.set(false);
    this.euService.limpar();
    this._sessao.set({ token, expiraEm: expiraDoJwt(token) });
    this.agendarAvisos();
  }

  // O acesso acabou: sem token, sem avisos e sem mais pedidos (o interceptor os recusa); o storage da outra aba fica como está.
  encerrarAcesso(): void {
    if (!this.emAcesso) return;
    this.pararAvisos();
    this._sessao.set(null);
    this.euService.limpar();
    this.acessoEncerrado.set(true);
  }

  // O "Passar a editar" troca o token pelo do acesso novo (mesmo caminho: só memória).
  trocarTokenDeAcesso(token: string): void {
    if (!this.emAcesso) return;
    this.entrarComAcesso(token);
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
      // Sair da aba do "ver como": só a memória desta aba; a sessão da equipe, guardada pela outra aba, fica
      this.emAcesso = false;
      marcarAbaDeAcesso(false);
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
    this.limpar();
    void this.router.navigate(['/login']);
  }
}

function abaDeAcesso(): boolean {
  try {
    return sessionStorage.getItem(CHAVE_ABA_DE_ACESSO) === '1';
  } catch {
    return false;
  }
}

function marcarAbaDeAcesso(sim: boolean): void {
  try {
    if (sim) sessionStorage.setItem(CHAVE_ABA_DE_ACESSO, '1');
    else sessionStorage.removeItem(CHAVE_ABA_DE_ACESSO);
  } catch {
    // Sem armazenamento: só a memória decide
  }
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
