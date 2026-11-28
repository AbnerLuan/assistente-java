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
import { LinksDeConta } from '../conta/links-de-conta';
import { BotaoDoGoogle } from '../conta/botao-do-google';
import { lerErroDoGoogle } from '../conta/hash-do-link';

@Component({
  selector: 'app-login-page',
  imports: [Apoio, TelaEntrada, LinksDeConta, BotaoDoGoogle],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './login.page.css',
  template: `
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
          @if (!administrador()) {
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
                ><span>Informe o usuário ou entre como administrador.</span>
              </p>
            }
            <app-apoio id="apoio-usuario" chave="login.usuario" />
          </div>
          }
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
            <button
              class="otz-botao otz-botao--secundario"
              type="button"
              data-alternar-administrador
              [disabled]="enviando()"
              (click)="alternarAdministrador()"
            >
              {{ administrador() ? 'Entrar com usuário' : 'Entrar como administrador' }}
            </button>
            <button class="otz-botao" type="submit" [disabled]="enviando() || !senha()">
              @if (enviando()) {
                <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Entrando…
              } @else {
                <i class="pi pi-sign-in" aria-hidden="true"></i>Entrar
              }
            </button>
          </div>
        </form>
        <app-botao-do-google />
        <app-links-de-conta />
      </section>
    </app-tela-entrada>
  `,
})
export class LoginPage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);

  // Spec 13: em branco, entra o administrador (ADMIN_PASSWORD), como antes.
  protected readonly usuario = signal('');
  protected readonly senha = signal('');
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);
  // Spec 37, D13: "Entrar como administrador" esconde o usuário e entra só com a senha.
  protected readonly administrador = signal(false);
  protected readonly usuarioFaltando = signal(false);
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
    // Spec C, C4: o retorno do Google com falha volta aqui com #erro=google, sem detalhe
    if (lerErroDoGoogle(inject(DOCUMENT))) {
      this.erro.set('Não foi possível entrar com o Google. Tente de novo ou entre com a senha.');
    }
    if (this.comSessao && !this.aviso && !this.avisoSessao) void this.router.navigate(['/']);
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected alternarAdministrador(): void {
    this.administrador.update((a) => !a);
    this.usuarioFaltando.set(false);
    if (this.administrador()) this.usuario.set('');
    afterNextRender(
      {
        write: () =>
          (this.administrador() ? this.campoSenha() : this.campoUsuario())?.nativeElement.focus(),
      },
      { injector: this.injector },
    );
  }

  continuar(): void {
    void this.router.navigateByUrl('/');
  }

  entrar(): void {
    // O gerenciador de senhas pode preencher sem disparar input nem change: vale o que o campo mostra
    const usuario = this.administrador() ? undefined : this.campoUsuario()?.nativeElement;
    const senha = this.campoSenha()?.nativeElement;
    if (usuario) this.usuario.set(usuario.value);
    if (senha) this.senha.set(senha.value);
    if (!this.senha() || this.enviando()) return;
    if (!this.administrador() && !this.usuario().trim()) {
      this.usuarioFaltando.set(true);
      afterNextRender({ write: () => this.campoUsuario()?.nativeElement.focus() }, { injector: this.injector });
      return;
    }
    this.usuarioFaltando.set(false);
    this.enviando.set(true);
    this.erro.set(null);
    this.erroDeCampo.set(false);
    const comUsuario = !!this.usuario().trim();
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
        this.erro.set(textoErroLogin(e, comUsuario));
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

function textoErroLogin(e: unknown, comUsuario = false): string {
  if (e instanceof HttpErrorResponse) {
    if (e.status === 401 && comUsuario) {
      return 'Usuário ou senha incorretos. Confira com o administrador do painel.';
    }
    if (e.status === 401) {
      return 'Senha incorreta. Tente de novo.';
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
