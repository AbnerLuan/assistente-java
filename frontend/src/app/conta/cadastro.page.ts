import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { TermoVigente } from '../core/api';
import { TelaEntrada } from '../shared/entrada/tela-entrada';
import { ContaService } from './conta.service';

const DO_CADASTRO = ['termos-de-uso', 'privacidade'];

// Spec C, C2: a pessoa informa o nome, o e-mail e aceita os termos de uso e a privacidade; a senha ela escolhe depois, no link que chega no e-mail.
@Component({
  selector: 'app-cadastro-page',
  imports: [TelaEntrada, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-tela-entrada titulo="Criar conta" subtitulo="Cadastre-se para usar o Deu Retorno.">
      <section class="otz-card" aria-labelledby="cadastro-marca">
        <p class="otz-secao__titulo" id="cadastro-marca" data-marca>Deu Retorno</p>
        @if (enviado()) {
          <div class="otz-estado" role="status" data-verifique>
            <p class="otz-estado__titulo">Verifique seu e-mail</p>
            <p class="otz-estado__texto">
              Se o endereço puder receber uma conta, enviamos um link de confirmação (vale por 24 horas). Abra o link para escolher sua senha.
            </p>
          </div>
        } @else {
          <form class="otz-grade" novalidate (submit)="$event.preventDefault(); enviar()">
            @if (erro(); as mensagem) {
              <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><span>{{ mensagem }}</span></div>
            }
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="nome">Seu nome</label>
              <input class="otz-campo__controle" id="nome" name="nome" maxlength="100" autocomplete="name" [value]="nome()" (input)="nome.set(valor($event))" />
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="email">E-mail</label>
              <input class="otz-campo__controle" id="email" name="email" type="email" maxlength="60" autocomplete="email" autocapitalize="none" [value]="email()" (input)="email.set(valor($event))" />
            </div>
            <!-- isca: escondido de quem usa a tela, um robô o preenche -->
            <div aria-hidden="true" style="position:absolute;left:-10000px">
              <input name="site" tabindex="-1" autocomplete="off" [value]="site()" (input)="site.set(valor($event))" />
            </div>
            <label class="otz-campo__rotulo" data-aceite>
              <input type="checkbox" [checked]="aceitou()" (change)="aceitou.set(marcado($event))" />
              Li e aceito os
              @for (t of termosDoCadastro(); track t.documento; let ultimo = $last) {
                <a [href]="'/api/conta/termos/' + t.documento + '/' + t.versao" target="_blank" rel="noopener">{{ t.titulo }}</a>{{ ultimo ? '' : ' e a ' }}
              }
            </label>
            <div class="otz-secao__acoes">
              <a class="otz-botao otz-botao--secundario" routerLink="/login">Já tenho conta</a>
              <button class="otz-botao" type="submit" [disabled]="enviando()">Criar conta</button>
            </div>
          </form>
        }
      </section>
    </app-tela-entrada>
  `,
})
export class CadastroPage {
  private readonly conta = inject(ContaService);
  protected readonly nome = signal('');
  protected readonly email = signal('');
  protected readonly site = signal('');
  protected readonly aceitou = signal(false);
  protected readonly enviando = signal(false);
  protected readonly enviado = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly termosDoCadastro = signal<TermoVigente[]>([]);

  constructor() {
    this.conta.termos().subscribe({
      next: (termos) => this.termosDoCadastro.set(termos.filter((t) => DO_CADASTRO.includes(t.documento))),
      error: () => this.erro.set('Não conseguimos carregar os termos. Tente de novo em instantes.'),
    });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  protected enviar(): void {
    if (this.enviando()) return;
    if (!this.nome().trim() || !this.email().trim()) {
      this.erro.set('Informe seu nome e seu e-mail.');
      return;
    }
    if (!this.aceitou() || this.termosDoCadastro().length < DO_CADASTRO.length) {
      this.erro.set('Aceite os termos de uso e a política de privacidade para continuar.');
      return;
    }
    this.enviando.set(true);
    this.erro.set(null);
    this.conta
      .cadastrar({
        nome: this.nome().trim(),
        email: this.email().trim(),
        aceites: this.termosDoCadastro().map((t) => ({ documento: t.documento, versao: t.versao })),
        site: this.site(),
      })
      .subscribe({
        next: () => {
          this.enviando.set(false);
          this.enviado.set(true);
        },
        error: (e: unknown) => {
          this.enviando.set(false);
          this.erro.set(textoDoErro(e));
        },
      });
  }
}

function textoDoErro(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    if (e.status === 422) return 'Confira o nome e o e-mail (sem acento nem +, até 60 caracteres).';
    if (e.status === 429) return 'Muitas tentativas. Espere um pouco e tente de novo.';
    if (e.status === 503) return 'Não conseguimos enviar o e-mail agora. Tente de novo em instantes.';
    if (e.status === 404) return 'O cadastro está fechado no momento.';
  }
  return 'Não foi possível criar a conta. Tente de novo em instantes.';
}
