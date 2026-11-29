import { ChangeDetectionStrategy, Component, DOCUMENT, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { lerCodigoDoGoogle } from './hash-do-link';

interface DocumentoPendente {
  documento: string;
  titulo: string;
  versao: string;
}

// "abner santos" vira "Abner": o Google entrega o nome como a pessoa o digitou
function primeiroNome(valor: unknown): string | null {
  if (typeof valor !== 'string') return null;
  const primeiro = valor.trim().split(/\s+/)[0];
  return primeiro ? primeiro.charAt(0).toUpperCase() + primeiro.slice(1) : null;
}

type Estado = 'trocando' | 'aceites' | 'erro';

// Spec C, C4 (D7): o retorno do Google cai em /admin/conta/google#c=<código>. O código (uso único, 60 s) sai da barra de endereço na hora e é trocado por POST pela sessão. Quem já tem conta
// entra; quem é novo recebe 409 aceite_pendente com os termos, aceita e repete a troca: nasce o cliente pendente, que segue para "aguardando ativação" (a fila da equipe, C3).
@Component({
  selector: 'app-google-page',
  imports: [MolduraDeEntrada, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .google__aceite {
      display: flex;
      align-items: flex-start;
      gap: var(--dr-esp-3);
      font-size: var(--dr-tx-14);
      line-height: var(--dr-lh-20);
      color: var(--dr-petroleo);
    }
    .google__aceite input {
      flex: none;
      width: 20px;
      height: 20px;
      margin: 0;
      accent-color: var(--dr-petroleo);
    }
  `,
  template: `
    <app-moldura-de-entrada>
      @switch (estado()) {
        @case ('trocando') {
          <div class="dr-cabecalho" role="status" data-trocando>
            <h1 class="dr-titulo">Entrando…</h1>
          </div>
        }
        @case ('aceites') {
          <div class="dr-cabecalho">
            <h1 class="dr-titulo" data-quase-la>{{ saudacao() }}</h1>
            @if (email(); as conta) {
              <p class="dr-nota" data-conta-google>{{ conta }}</p>
            }
            <p class="dr-subtitulo">Para criar a conta, leia e aceite:</p>
          </div>
          <form class="dr-form" novalidate (submit)="$event.preventDefault(); aceitar()">
            @if (erro(); as mensagem) {
              <p class="dr-aviso dr-aviso--erro" role="alert" data-erro>{{ mensagem }}</p>
            }
            <label class="google__aceite" data-aceite>
              <input type="checkbox" [checked]="aceitou()" (change)="aceitou.set(marcado($event))" />
              <span>
                Li e aceito os
                @for (d of documentos(); track d.documento; let ultimo = $last) {
                  <a [routerLink]="['/termos', d.documento, d.versao]" target="_blank" rel="noopener">{{ d.titulo }}</a>{{ ultimo ? '' : ' e a ' }}
                }
              </span>
            </label>
            <button class="dr-botao" type="submit" [disabled]="enviando()" [attr.aria-busy]="enviando() ? 'true' : null">Criar conta</button>
          </form>
        }
        @default {
          <div class="dr-cabecalho" role="alert" data-erro-google>
            <h1 class="dr-titulo">{{ titulo() }}</h1>
            <p class="dr-subtitulo">{{ erro() }}</p>
            <a class="dr-botao" routerLink="/login">Voltar ao login</a>
          </div>
        }
      }
    </app-moldura-de-entrada>
  `,
})
export class GooglePage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly codigo: string | null = lerCodigoDoGoogle(inject(DOCUMENT));
  protected readonly estado = signal<Estado>('trocando');
  protected readonly documentos = signal<DocumentoPendente[]>([]);
  // O servidor pode mandar quem é a conta do Google (nome e e-mail) junto dos documentos; sem isso a tela fica só com "Quase lá"
  protected readonly nome = signal<string | null>(null);
  protected readonly email = signal<string | null>(null);
  protected readonly saudacao = computed(() => (this.nome() ? `Quase lá, ${this.nome()}` : 'Quase lá'));
  protected readonly aceitou = signal(false);
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly titulo = signal('Não foi possível entrar');

  constructor() {
    if (!this.codigo) {
      this.falhar(410);
      return;
    }
    this.auth.trocarCodigoDoGoogle(this.codigo).subscribe({
      next: () => void this.router.navigateByUrl('/'),
      error: (e: unknown) => {
        if (e instanceof HttpErrorResponse && e.status === 409 && e.error?.detail === 'aceite_pendente') {
          this.documentos.set(Array.isArray(e.error.documentos) ? (e.error.documentos as DocumentoPendente[]) : []);
          this.nome.set(primeiroNome(e.error.nome));
          this.email.set(typeof e.error.email === 'string' && e.error.email.trim() ? e.error.email.trim() : null);
          this.estado.set('aceites');
        } else {
          this.falhar(e);
        }
      },
    });
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  protected aceitar(): void {
    if (this.enviando() || !this.codigo) return;
    if (!this.aceitou() || this.documentos().length === 0) {
      this.erro.set('Aceite os documentos para continuar.');
      return;
    }
    this.enviando.set(true);
    this.erro.set(null);
    const aceites = this.documentos().map((d) => ({ documento: d.documento, versao: d.versao }));
    this.auth.trocarCodigoDoGoogle(this.codigo, aceites).subscribe({
      // O cliente novo nasce pendente: vai direto para "aguardando ativação"
      next: () => void this.router.navigateByUrl('/conta/aguardando'),
      error: (e: unknown) => {
        this.enviando.set(false);
        this.falhar(e);
      },
    });
  }

  private falhar(e: unknown): void {
    const status = typeof e === 'number' ? e : e instanceof HttpErrorResponse ? e.status : 0;
    const detalhe = e instanceof HttpErrorResponse ? (e.error?.detail as string | undefined) : undefined;
    this.titulo.set('Não foi possível entrar');
    if (status === 410) {
      this.erro.set('O link venceu ou já foi usado. Entre com o Google de novo.');
    } else if (status === 409 && detalhe === 'conta_existente') {
      this.titulo.set('Já existe uma conta com este e-mail');
      this.erro.set('Este e-mail já tem conta. Entre com seu e-mail e senha. Se não lembra da senha, use "Esqueci a senha" no login.');
    } else if (status === 409) {
      this.erro.set('Esta conta já está ligada a outro login do Google. Entre com a senha.');
    } else if (status === 401) {
      this.erro.set('Esta conta não está disponível para entrar. Fale com a equipe do Deu Retorno.');
    } else if (status === 422) {
      this.erro.set('Este e-mail do Google não pode ser usado para criar a conta. Use outra conta Google ou cadastre-se com outro e-mail.');
    } else if (status === 429) {
      this.erro.set('Muitas tentativas. Espere um minuto e tente de novo.');
    } else {
      this.erro.set('Não foi possível concluir. Tente de novo em instantes.');
    }
    this.estado.set('erro');
  }
}
