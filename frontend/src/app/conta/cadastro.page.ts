import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { PassosDoCadastro } from '../shared/entrada/passos-do-cadastro';
import { TermoVigente } from '../core/api';
import { MedicaoService } from '../core/medicao.service';
import { AvisoDeCookies } from './aviso-de-cookies';
import { BotaoDoGoogle } from './botao-do-google';
import { ContaService } from './conta.service';

const ESPERA_DO_REENVIO = 45;
const DO_CADASTRO = ['termos-de-uso', 'privacidade'];
// Só o que falta para o e-mail ter cara de e-mail (o servidor confere o resto e responde 422)
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const ICONE_ERRO = 'M12 7.5v5.5M12 16.5v.5';

// Spec C, C2 e spec Y (marca): a pessoa informa só o nome e o e-mail; a senha e o aceite dos termos vêm na tela que o link do e-mail abre (quem aceita é quem abre o link: a caixa "Li e aceito" está lá, em conta/verificar.page.ts; spec Z, E7).
// A resposta é sempre a mesma (202), exista o e-mail ou não: a tela nunca diz que um e-mail já tem conta.
@Component({
  selector: 'app-cadastro-page',
  imports: [MolduraDeEntrada, PassosDoCadastro, BotaoDoGoogle, RouterLink, AvisoDeCookies],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .cadastro__envelope {
      width: 64px;
      height: 64px;
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--dr-coral-texto);
      background: var(--dr-coral-100);
      border-radius: var(--dr-raio-bloco);
    }
    .cadastro__envelope svg {
      width: 30px;
      height: 30px;
    }
    .cadastro__acoes {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-3);
    }
    .cadastro__email {
      font-weight: var(--dr-peso-semi);
      color: var(--dr-petroleo);
    }
    .cadastro__isca {
      position: absolute;
      left: -10000px;
    }
    .cadastro__enviar {
      margin-top: var(--dr-esp-2);
    }
    .cadastro__titulo:focus {
      outline: none;
    }
  `,
  template: `
    <app-moldura-de-entrada pergunta="Já tem conta?" linkTexto="Entrar" linkRota="/login" [venda]="true">
      @if (enviado()) {
        <span class="cadastro__envelope" aria-hidden="true">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="5" width="18" height="14" rx="3" /><path d="m4 8 8 6 8-6" /></svg>
        </span>
        <div class="dr-cabecalho" role="status" data-verifique>
          <h1 class="dr-titulo cadastro__titulo" #tituloConfira tabindex="-1">Confira seu e-mail</h1>
          <p class="dr-subtitulo">
            Enviamos um link para <strong class="cadastro__email" data-email-enviado>{{ emailEnviado() }}</strong>. Abra o e-mail e toque no botão para confirmar a conta.
          </p>
        </div>
        <div class="cadastro__acoes">
          <button class="dr-botao dr-botao--contorno" type="button" [disabled]="restante() > 0 || reenviando()" (click)="reenviar()" data-reenviar>
            {{ restante() > 0 ? 'Reenviar em ' + relogio() : reenviando() ? 'Reenviando…' : 'Reenviar e-mail' }}
          </button>
          <a class="dr-link-alvo" href="" (click)="$event.preventDefault(); outroEmail()" data-outro-email>Usar outro e-mail</a>
        </div>
        @if (erroDoReenvio(); as mensagem) {
          <p class="dr-aviso dr-aviso--erro" role="alert" data-erro-reenvio>{{ mensagem }}</p>
        }
        <p class="dr-aviso dr-aviso--info">
          <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path d="M12 11v6M12 7.5v.5" /></svg>
          <span>Não chegou em 2 minutos? Olhe a caixa de spam ou de promoções.</span>
        </p>
        <app-passos-do-cadastro titulo="Falta pouco" [atual]="0" />
      } @else {
        <div class="dr-cabecalho">
          <h1 class="dr-titulo">Crie sua conta</h1>
          <p class="dr-subtitulo">Dois campos agora. O resto a gente pergunta depois.</p>
        </div>
        <app-botao-do-google divisor="ou com seu e-mail" />
        <form class="dr-form" novalidate [attr.aria-busy]="enviando() ? 'true' : null" (submit)="$event.preventDefault(); enviar()">
          <div class="dr-campo" [class.dr-campo--invalido]="erroDoNome()" [class.dr-campo--valido]="nomeOk()">
            <label class="dr-campo__rotulo" for="nome">Seu nome</label>
            <div class="dr-campo__caixa">
              <input
                #campoNome
                class="dr-campo__controle"
                id="nome"
                name="nome"
                type="text"
                maxlength="100"
                autocomplete="name"
                [attr.aria-invalid]="erroDoNome() ? 'true' : null"
                [attr.aria-describedby]="erroDoNome() ? 'erro-nome' : null"
                [value]="nome()"
                (input)="nome.set(valor($event))"
                (blur)="nomeTocado.set(true)"
              />
              @if (nomeOk()) {
                <svg class="dr-campo__check" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" data-check><path d="m5 12.5 4.5 4.5L19 7.5" /></svg>
              }
            </div>
            @if (erroDoNome(); as mensagem) {
              <p class="dr-campo__erro" id="erro-nome" data-erro-nome>
                <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path [attr.d]="iconeErro" /></svg>
                <span>{{ mensagem }}</span>
              </p>
            }
          </div>
          <div class="dr-campo" [class.dr-campo--invalido]="erroDoEmail()" [class.dr-campo--valido]="emailOk()">
            <label class="dr-campo__rotulo" for="email">E-mail</label>
            <div class="dr-campo__caixa">
              <input
                #campoEmail
                class="dr-campo__controle"
                id="email"
                name="email"
                type="email"
                inputmode="email"
                maxlength="60"
                autocomplete="email"
                autocapitalize="none"
                spellcheck="false"
                placeholder="voce@seunegocio.com.br"
                [attr.aria-invalid]="erroDoEmail() ? 'true' : null"
                [attr.aria-describedby]="erroDoEmail() ? 'erro-email dica-email' : 'dica-email'"
                [value]="email()"
                (input)="email.set(valor($event))"
                (blur)="emailTocado.set(true)"
              />
              @if (emailOk()) {
                <svg class="dr-campo__check" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" data-check><path d="m5 12.5 4.5 4.5L19 7.5" /></svg>
              }
            </div>
            @if (erroDoEmail(); as mensagem) {
              <p class="dr-campo__erro" id="erro-email" data-erro-email>
                <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path [attr.d]="iconeErro" /></svg>
                <span>{{ mensagem }}</span>
              </p>
            }
            <p class="dr-campo__dica" id="dica-email">Você recebe um e-mail para confirmar a conta.</p>
          </div>
          <!-- isca: escondido de quem usa a tela, um robô o preenche -->
          <div class="cadastro__isca" aria-hidden="true">
            <input name="site" tabindex="-1" autocomplete="off" [value]="site()" (input)="site.set(valor($event))" />
          </div>
          @if (erro(); as mensagem) {
            <p class="dr-aviso dr-aviso--erro" role="alert" data-erro>
              <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path [attr.d]="iconeErro" /></svg>
              <span>{{ mensagem }}</span>
            </p>
          }
          <button class="dr-botao cadastro__enviar" type="submit" [disabled]="enviando()" [attr.aria-busy]="enviando() ? 'true' : null" data-criar>
            @if (enviando()) {
              <svg class="dr-giro" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" aria-hidden="true"><path d="M12 3a9 9 0 1 0 9 9" /></svg>
              Criando sua conta…
            } @else {
              Criar minha conta
            }
          </button>
          <p class="dr-nota dr-nota--centro">30 dias de teste. A cobrança só começa no dia 31.</p>
        </form>
        <p class="dr-nota dr-nota--aceite" data-aceite-cadastro>
          Depois de confirmar o e-mail, você marca a caixa “Li e aceito” para os
          @if (termoDeUso(); as t) {
            <a [routerLink]="linkDoTermo(t)" target="_blank" rel="noopener">Termos de uso</a>
          } @else {
            Termos de uso
          }
          e a
          @if (politica(); as t) {
            <a [routerLink]="linkDoTermo(t)" target="_blank" rel="noopener">Política de privacidade</a>.
          } @else {
            Política de privacidade.
          }
        </p>
        <app-passos-do-cadastro />
      }
      <app-aviso-de-cookies />
    </app-moldura-de-entrada>
  `,
})
export class CadastroPage {
  private readonly conta = inject(ContaService);
  private readonly medicao = inject(MedicaoService);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly iconeErro = ICONE_ERRO;
  protected readonly nome = signal('');
  protected readonly email = signal('');
  protected readonly site = signal('');
  protected readonly nomeTocado = signal(false);
  protected readonly emailTocado = signal(false);
  protected readonly enviando = signal(false);
  protected readonly enviado = signal(false);
  protected readonly emailEnviado = signal('');
  protected readonly erro = signal<string | null>(null);
  protected readonly restante = signal(0);
  protected readonly reenviando = signal(false);
  protected readonly erroDoReenvio = signal<string | null>(null);
  private readonly termos = signal<TermoVigente[]>([]);
  private relogioId: ReturnType<typeof setInterval> | null = null;
  private readonly campoNome = viewChild<ElementRef<HTMLInputElement>>('campoNome');
  private readonly campoEmail = viewChild<ElementRef<HTMLInputElement>>('campoEmail');
  private readonly tituloConfira = viewChild<ElementRef<HTMLElement>>('tituloConfira');

  // A validação aparece ao sair do campo (ou no envio) e some assim que o valor fica válido
  private readonly textoDoNome = computed(() => (this.nome().trim() ? null : 'Digite seu nome.'));
  private readonly textoDoEmail = computed(() => {
    const email = this.email().trim();
    if (!email) return 'Digite seu e-mail.';
    return EMAIL.test(email) ? null : 'Falta o final do e-mail, como em nome@empresa.com.br.';
  });
  protected readonly erroDoNome = computed(() => (this.nomeTocado() ? this.textoDoNome() : null));
  protected readonly erroDoEmail = computed(() => (this.emailTocado() ? this.textoDoEmail() : null));
  protected readonly nomeOk = computed(() => this.nomeTocado() && !this.textoDoNome());
  protected readonly emailOk = computed(() => this.emailTocado() && !this.textoDoEmail());
  protected readonly relogio = computed(() => {
    const s = this.restante();
    return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
  });
  protected readonly termoDeUso = computed(() => this.termos().find((t) => t.documento === DO_CADASTRO[0]) ?? null);
  protected readonly politica = computed(() => this.termos().find((t) => t.documento === DO_CADASTRO[1]) ?? null);

  constructor() {
    // A origem do acesso que o site repassa na URL (utm_*, fbclid, gclid, origem, ref); só em memória até o cadastro sair
    this.medicao.capturarOrigem();
    // As versões vigentes dos termos; se a consulta falha, a frase fica sem os links (o aceite de verdade é na tela do link)
    this.conta.termos().subscribe({ next: (t) => this.termos.set(t), error: () => this.termos.set([]) });
    this.destroyRef.onDestroy(() => this.pararRelogio());
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected linkDoTermo(t: TermoVigente): string {
    return `/termos/${encodeURIComponent(t.documento)}/${encodeURIComponent(t.versao)}`;
  }

  protected enviar(): void {
    if (this.enviando()) return;
    // O preenchimento automático pode não disparar input: vale o que o campo mostra
    const nome = this.campoNome()?.nativeElement;
    const email = this.campoEmail()?.nativeElement;
    if (nome) this.nome.set(nome.value);
    if (email) this.email.set(email.value);
    this.nomeTocado.set(true);
    this.emailTocado.set(true);
    if (this.textoDoNome() || this.textoDoEmail()) {
      (this.textoDoNome() ? this.campoNome() : this.campoEmail())?.nativeElement.focus();
      return;
    }
    this.enviando.set(true);
    this.erro.set(null);
    this.conta
      .cadastrar({
        nome: this.nome().trim(),
        email: this.email().trim(),
        site: this.site(),
      })
      .subscribe({
        next: () => {
          this.medicao.registrar('cadastro_criado');
          this.enviando.set(false);
          this.emailEnviado.set(this.email().trim());
          this.enviado.set(true);
          this.contar();
          this.focar(() => this.tituloConfira());
        },
        error: (e: unknown) => {
          this.enviando.set(false);
          this.erro.set(textoDoErro(e));
        },
      });
  }

  protected reenviar(): void {
    if (this.restante() > 0 || this.reenviando()) return;
    this.reenviando.set(true);
    this.erroDoReenvio.set(null);
    this.conta.reenviar(this.emailEnviado()).subscribe({
      next: () => {
        this.reenviando.set(false);
        this.contar();
      },
      error: (e: unknown) => {
        this.reenviando.set(false);
        this.erroDoReenvio.set(
          e instanceof HttpErrorResponse && e.status === 429
            ? 'Muitas tentativas. Espere um pouco e tente de novo.'
            : 'Não deu para reenviar agora. Tente de novo em instantes.',
        );
      },
    });
  }

  // Volta ao formulário com o que foi digitado, para corrigir o e-mail
  protected outroEmail(): void {
    this.pararRelogio();
    this.restante.set(0);
    this.erroDoReenvio.set(null);
    this.enviado.set(false);
    this.focar(() => this.campoEmail());
  }

  private contar(): void {
    this.pararRelogio();
    this.restante.set(ESPERA_DO_REENVIO);
    this.relogioId = setInterval(() => {
      const s = Math.max(this.restante() - 1, 0);
      this.restante.set(s);
      if (s === 0) this.pararRelogio();
    }, 1000);
  }

  private pararRelogio(): void {
    if (this.relogioId !== null) clearInterval(this.relogioId);
    this.relogioId = null;
  }

  private focar(alvo: () => ElementRef<HTMLElement> | undefined): void {
    afterNextRender({ write: () => alvo()?.nativeElement.focus() }, { injector: this.injector });
  }
}

function textoDoErro(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    if (e.status === 422) return 'Confira o nome e o e-mail: sem acento nem +, até 60 caracteres.';
    if (e.status === 429) return 'Muitas tentativas. Espere um pouco e tente de novo.';
    if (e.status === 404) return 'O cadastro está fechado no momento.';
  }
  return 'Não deu para criar a conta agora. Seus dados continuam aqui: tente de novo em instantes.';
}
