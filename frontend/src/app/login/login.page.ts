import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router } from '@angular/router';
import {
  AuthService,
  MOTIVO_OUTRO_PAINEL,
  MOTIVO_RENOVAR,
  MOTIVO_SESSAO,
  voltaInterna,
} from '../core/auth.service';
import { mensagemErro } from '../shared/erro';
import { Apoio } from '../shared/ajuda/apoio';
import { TelaEntrada } from '../shared/entrada/tela-entrada';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { ConfigDaConta } from '../core/api';
import { ContaService } from '../conta/conta.service';
import { LinksDeConta } from '../conta/links-de-conta';
import { BotaoDoGoogle } from '../conta/botao-do-google';
import { lerErroDoGoogle } from '../conta/hash-do-link';

@Component({
  selector: 'app-login-page',
  imports: [Apoio, TelaEntrada, MolduraDeEntrada, LinksDeConta, BotaoDoGoogle],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './login.page.css',
  template: `
    @if (config() === undefined) {
      <!-- Spec Y: até saber o perfil (a config pública), nada; assim o login não pisca de um layout para o outro -->
    } @else if (config(); as config) {
      <app-moldura-de-entrada
        pergunta="Ainda não tem conta?"
        linkTexto="Criar conta"
        [linkRota]="config.cadastro_aberto ? '/cadastro' : null"
      >
        <div class="dr-cabecalho">
          <h1 class="dr-titulo">Entrar</h1>
          <p class="dr-subtitulo">Entre com seu e-mail e senha para abrir o painel.</p>
        </div>
        <app-botao-do-google divisor="ou com seu e-mail" [config]="config" />
        <form
          class="dr-form"
          novalidate
          [attr.aria-busy]="enviando() ? 'true' : null"
          (submit)="$event.preventDefault(); entrar()"
        >
          @if (aviso) {
            <p class="dr-aviso dr-aviso--alerta" role="alert" data-aviso="outro-painel">
              <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path [attr.d]="iconeErro" /></svg>
              <span>{{ aviso }}</span>
            </p>
          }
          @if (avisoSessao) {
            <p class="dr-aviso dr-aviso--alerta" role="alert" data-aviso="sessao">
              <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path [attr.d]="iconeErro" /></svg>
              <span>{{ avisoSessao }}</span>
            </p>
          }
          @if (erro() && !erroDeCampo()) {
            <p #caixaErro class="dr-aviso dr-aviso--erro" id="erro-login" role="alert" tabindex="-1">
              <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path [attr.d]="iconeErro" /></svg>
              <span>{{ erro() }}</span>
            </p>
          }
          <div class="dr-campo" [class.dr-campo--invalido]="usuarioFaltando()">
            <label class="dr-campo__rotulo" for="usuario">E-mail</label>
            <input
              #campoUsuario
              class="dr-campo__controle"
              id="usuario"
              type="text"
              inputmode="email"
              name="usuario"
              autocomplete="username"
              autocapitalize="none"
              spellcheck="false"
              maxlength="60"
              [attr.aria-invalid]="usuarioFaltando() ? true : null"
              [attr.aria-describedby]="usuarioFaltando() ? 'erro-usuario' : null"
              [attr.disabled]="enviando() ? '' : null"
              [value]="usuario()"
              (input)="usuario.set(valorDe($event)); usuarioFaltando.set(false)"
              (change)="usuario.set(valorDe($event))"
            />
            @if (usuarioFaltando()) {
              <p class="dr-campo__erro" id="erro-usuario">
                <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path [attr.d]="iconeErro" /></svg>
                <span>Digite seu e-mail.</span>
              </p>
            }
          </div>
          <div class="dr-campo" [class.dr-campo--invalido]="erroDeCampo() || senhaFaltando()">
            <label class="dr-campo__rotulo" for="senha">Senha</label>
            <div class="dr-campo__caixa">
              <input
                #campoSenha
                class="dr-campo__controle dr-campo__controle--olho"
                id="senha"
                [type]="senhaVisivel() ? 'text' : 'password'"
                name="senha"
                autocomplete="current-password"
                [attr.aria-invalid]="erroDeCampo() || senhaFaltando() ? true : null"
                [attr.aria-describedby]="erroDeCampo() ? 'erro-login' : senhaFaltando() ? 'erro-senha' : null"
                [attr.disabled]="enviando() ? '' : null"
                [value]="senha()"
                (input)="senha.set(valorDe($event)); senhaFaltando.set(false)"
                (change)="senha.set(valorDe($event))"
                required
              />
              <button
                class="dr-campo__olho"
                type="button"
                data-mostrar-senha
                [attr.aria-label]="senhaVisivel() ? 'Esconder a senha' : 'Mostrar a senha'"
                [attr.aria-pressed]="senhaVisivel()"
                (click)="senhaVisivel.set(!senhaVisivel())"
              >
                @if (senhaVisivel()) {
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 3l18 18M10.6 10.6a2 2 0 0 0 2.8 2.8M9.9 5.2A9.8 9.8 0 0 1 12 5c5 0 8.5 4.3 9.5 7a11.6 11.6 0 0 1-2.6 3.9M6.3 6.4A11.8 11.8 0 0 0 2.5 12c1 2.7 4.5 7 9.5 7a9.6 9.6 0 0 0 4-.9" /></svg>
                } @else {
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2.5 12C3.5 9.3 7 5 12 5s8.5 4.3 9.5 7c-1 2.7-4.5 7-9.5 7s-8.5-4.3-9.5-7Z" /><circle cx="12" cy="12" r="3" /></svg>
                }
              </button>
            </div>
            @if (senhaFaltando()) {
              <p class="dr-campo__erro" id="erro-senha" data-erro-senha>
                <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path [attr.d]="iconeErro" /></svg>
                <span>Digite sua senha.</span>
              </p>
            }
            @if (erroDeCampo()) {
              <p class="dr-campo__erro" id="erro-login" role="alert">
                <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path [attr.d]="iconeErro" /></svg>
                <span>{{ erro() }}</span>
              </p>
            }
          </div>
          @if (aviso && comSessao) {
            <button class="dr-botao dr-botao--contorno" type="button" (click)="continuar()">Continuar neste painel</button>
          }
          <button class="dr-botao" type="submit" [disabled]="enviando()" [attr.aria-busy]="enviando() ? 'true' : null">
            @if (enviando()) {
              <svg class="dr-giro" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" aria-hidden="true"><path d="M12 3a9 9 0 1 0 9 9" /></svg>
              Entrando…
            } @else {
              Entrar
            }
          </button>
        </form>
        <app-links-de-conta [config]="config" [comCriar]="false" />
      </app-moldura-de-entrada>
    } @else {
    <app-tela-entrada titulo="Entrar" subtitulo="Entre com o seu usuário e senha para abrir o painel.">
      <section class="otz-card" aria-labelledby="login-marca">
        <div class="otz-secao__cabecalho">
          <p class="otz-secao__titulo" id="login-marca" data-marca>Assistente</p>
          <span class="otz-tag otz-tag--neutra otz-tag--pequena">Painel</span>
        </div>
        <!-- Sem FormsModule: o ngModel poria classes ng-* fora do design system -->
        <form
          class="otz-grade"
          novalidate
          [attr.aria-busy]="enviando() ? 'true' : null"
          (submit)="$event.preventDefault(); entrar()"
        >
          @if (aviso) {
            <div class="otz-mensagem otz-mensagem--alerta" role="alert" data-aviso="outro-painel">
              <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>{{ aviso }}</span>
            </div>
          }
          @if (avisoSessao) {
            <div class="otz-mensagem otz-mensagem--alerta" role="alert" data-aviso="sessao">
              <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>{{ avisoSessao }}</span>
            </div>
          }
          @if (erro() && !erroDeCampo()) {
            <div #caixaErro class="otz-mensagem otz-mensagem--erro" id="erro-login" role="alert" tabindex="-1">
              <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
            </div>
          }
          <div class="otz-campo" [class.otz-campo--invalido]="usuarioFaltando()">
            <label class="otz-campo__rotulo" for="usuario">Usuário</label>
            <input
              #campoUsuario
              class="otz-campo__controle"
              id="usuario"
              type="text"
              name="usuario"
              autocomplete="username"
              autocapitalize="none"
              spellcheck="false"
              maxlength="60"
              [attr.aria-invalid]="usuarioFaltando() ? true : null"
              [attr.aria-describedby]="usuarioFaltando() ? 'erro-usuario apoio-usuario' : 'apoio-usuario'"
              [attr.disabled]="enviando() ? '' : null"
              [value]="usuario()"
              (input)="usuario.set(valorDe($event))"
              (change)="usuario.set(valorDe($event))"
            />
            @if (usuarioFaltando()) {
              <p class="otz-campo__erro" id="erro-usuario">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span>Informe o usuário.</span>
              </p>
            }
            <app-apoio id="apoio-usuario" chave="login.usuario" />
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="erroDeCampo()">
            <label class="otz-campo__rotulo" for="senha">Senha</label>
            <input
              #campoSenha
              class="otz-campo__controle"
              id="senha"
              type="password"
              name="senha"
              autocomplete="current-password"
              [attr.aria-invalid]="erroDeCampo() ? true : null"
              [attr.aria-describedby]="erroDeCampo() ? 'erro-login' : null"
              [attr.disabled]="enviando() ? '' : null"
              [value]="senha()"
              (input)="senha.set(valorDe($event))"
              (change)="senha.set(valorDe($event))"
              required
            />
            @if (erroDeCampo()) {
              <p class="otz-campo__erro" id="erro-login" role="alert">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
              </p>
            }
          </div>
          <div class="otz-secao__acoes login__acoes">
            @if (aviso && comSessao) {
              <button class="otz-botao otz-botao--secundario" type="button" (click)="continuar()">
                Continuar neste painel
              </button>
            }
            <button class="otz-botao" type="submit" [disabled]="enviando() || !senha()">
              @if (enviando()) {
                <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Entrando…
              } @else {
                <i class="pi pi-sign-in" aria-hidden="true"></i>Entrar
              }
            </button>
          </div>
        </form>
        <app-botao-do-google [config]="null" />
        <app-links-de-conta [config]="null" />
      </section>
    </app-tela-entrada>
    }
  `,
})
export class LoginPage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);

  // Spec X: o administrador também entra com usuário e senha; o formulário só com a senha acabou.
  protected readonly usuario = signal('');
  protected readonly senha = signal('');
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly usuarioFaltando = signal(false);
  protected readonly senhaFaltando = signal(false);
  protected readonly senhaVisivel = signal(false);
  // Spec Y: a marca Deu Retorno só no ATENDIMENTO, que é onde GET /api/conta/config existe (no PESSOAL dá 404 e o login fica como sempre foi);
  // a mesma resposta serve ao botão do Google e aos links de conta
  // undefined: ainda consultando; null: sem a rota (PESSOAL) ou a consulta falhou
  protected readonly config = signal<ConfigDaConta | null | undefined>(undefined);
  protected readonly iconeErro = 'M12 7.5v5.5M12 16.5v.5';
  // Só o 401 é erro do campo Senha; os outros (servidor, conexão) são do formulário.
  protected readonly erroDeCampo = signal(false);
  private readonly campoUsuario = viewChild<ElementRef<HTMLInputElement>>('campoUsuario');
  private readonly campoSenha = viewChild<ElementRef<HTMLInputElement>>('campoSenha');
  private readonly caixaErro = viewChild<ElementRef<HTMLElement>>('caixaErro');
  // Spec 09: veio do /entrar com um passe recusado, vencido ou ausente.
  protected readonly aviso =
    inject(ActivatedRoute).snapshot.queryParamMap.get('motivo') === MOTIVO_OUTRO_PAINEL
      ? 'Não foi possível entrar pelo outro painel; entre com a senha'
      : null;

  // Spec 40, D1: sessão vencida (ou prestes a vencer, com "Continuar conectado") e a tela de origem.
  private readonly motivo = inject(ActivatedRoute).snapshot.queryParamMap.get('motivo');
  protected readonly avisoSessao =
    this.motivo === MOTIVO_SESSAO
      ? 'Sua sessão expirou. Entre de novo'
      : this.motivo === MOTIVO_RENOVAR
        ? 'Sua sessão vai expirar. Entre de novo para continuar conectado'
        : null;
  // Só rota interna do painel; qualquer outra coisa em `volta` é ignorada
  private readonly volta = voltaInterna(inject(ActivatedRoute).snapshot.queryParamMap.get('volta'));

  // Com o aviso, a sessão que já existia neste painel continua (a falha do /entrar não a derruba:
  // numa aba duplicada, derrubar sairia também da aba original), e a tela oferece voltar a ela.
  protected readonly comSessao = this.auth.autenticado();

  constructor() {
    inject(ContaService)
      .config()
      .subscribe({ next: (c) => this.config.set(c && typeof c === 'object' ? c : null), error: () => this.config.set(null) });
    // Spec C, C4: o retorno do Google com falha volta aqui com #erro=google, sem detalhe
    if (lerErroDoGoogle(inject(DOCUMENT))) {
      this.erro.set('Não foi possível entrar com o Google. Tente de novo ou entre com a senha.');
    }
    if (this.comSessao && !this.aviso && !this.avisoSessao) void this.router.navigate(['/']);
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  continuar(): void {
    void this.router.navigateByUrl('/');
  }

  entrar(): void {
    // O gerenciador de senhas pode preencher sem disparar input nem change: vale o que o campo mostra
    const usuario = this.campoUsuario()?.nativeElement;
    const senha = this.campoSenha()?.nativeElement;
    if (usuario) this.usuario.set(usuario.value);
    if (senha) this.senha.set(senha.value);
    if (this.enviando()) return;
    // Spec Z, E2: campo vazio avisa e leva o foco ao primeiro vazio, como o cadastro faz (a tela sem a marca não tem o botão ativo sem senha: não muda)
    const semUsuario = !this.usuario().trim();
    const semSenha = !this.senha();
    if (semSenha && this.config() === null) return;
    if (semUsuario || semSenha) {
      this.usuarioFaltando.set(semUsuario);
      this.senhaFaltando.set(semSenha);
      const primeiro = semUsuario ? this.campoUsuario() : this.campoSenha();
      afterNextRender({ write: () => primeiro?.nativeElement.focus() }, { injector: this.injector });
      return;
    }
    this.usuarioFaltando.set(false);
    this.senhaFaltando.set(false);
    this.enviando.set(true);
    this.erro.set(null);
    this.erroDeCampo.set(false);
    // O guard das telas espera o /api/eu e leva o usuário à primeira tela permitida (ou à troca de senha)
    this.auth.login(this.senha(), this.usuario()).subscribe({
      next: () => {
        this.enviando.set(false);
        // O guard da raiz leva à tela inicial do perfil (Conversas no PESSOAL)
        void this.router.navigateByUrl(this.volta ?? '/');
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        // A resposta pode chegar depois de sair da tela (sem view, o afterNextRender lança NG0911)
        if (this.destroyRef.destroyed) return;
        const deCampo = e instanceof HttpErrorResponse && e.status === 401;
        this.erroDeCampo.set(deCampo);
        this.erro.set(textoErroLogin(e));
        // O botão desabilitado durante o envio perdeu o foco: ele vai para onde está o erro
        afterNextRender(
          {
            write: () =>
              (deCampo ? this.campoSenha() : this.caixaErro())?.nativeElement.focus(),
          },
          { injector: this.injector },
        );
      },
    });
  }
}

function textoErroLogin(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    if (e.status === 401) {
      return 'Usuário ou senha incorretos. Confira com o administrador do painel.';
    }
    if (e.status === 429) {
      return mensagemErro(e, 'Muitas tentativas erradas. Espere um minuto e tente de novo.');
    }
    // Spec 22: a tela é pública; o detail de um 5xx pode citar variáveis, o .env ou o erro interno,
    // e não aparece aqui.
    if (e.status === 503) {
      return 'O painel não está configurado no servidor. Avise o administrador do painel.';
    }
    if (e.status >= 500 && e.status <= 599) {
      return 'O servidor não conseguiu concluir a entrada. Tente de novo em instantes.';
    }
    if (e.status === 0) {
      return 'Sem conexão com o servidor. Confira se o painel está no ar e tente de novo.';
    }
  }
  return `${semPonto(mensagemErro(e, 'Não foi possível entrar'))}. Tente de novo em instantes.`;
}

// O detail do backend pode ou não terminar em ponto; a frase de ação vem depois.
function semPonto(texto: string): string {
  return texto.replace(/[.\s]+$/, '');
}
