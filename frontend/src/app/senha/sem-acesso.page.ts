import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { MarcaService } from '../core/marca.service';
import { TelaEntrada } from '../shared/entrada/tela-entrada';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// Spec 13: usuário do painel sem nenhuma função liberada neste perfil.
@Component({
  selector: 'app-sem-acesso-page',
  imports: [TelaEntrada],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-tela-entrada
      titulo="Sem acesso"
      subtitulo="O que você pode ver neste painel depende das funções que o administrador liberou."
    >
      <section class="otz-card" aria-labelledby="sem-acesso-titulo">
        <div class="otz-secao__cabecalho">
          <p class="otz-secao__titulo" data-marca>{{ marca.nome() }}</p>
          <!-- Spec 22: o Sair fica visível também conferindo; sair não depende do servidor -->
          <div class="otz-secao__acoes">
            <button class="otz-botao otz-botao--secundario" type="button" (click)="auth.sair()">
              <i class="pi pi-sign-out" aria-hidden="true"></i>Sair
            </button>
          </div>
        </div>
        @if (conferindo()) {
          <div class="otz-estado" role="status" aria-busy="true">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
            <p class="otz-estado__titulo" id="sem-acesso-titulo">Conferindo suas permissões</p>
            <span class="otz-esqueleto otz-esqueleto--titulo"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto"></span>
          </div>
        } @else if (euService.bloqueado()) {
          <div class="otz-estado" role="alert" data-erro="eu">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
            <p class="otz-estado__titulo" id="sem-acesso-titulo">Permissões indisponíveis</p>
            <p class="otz-estado__texto">
              Não foi possível carregar o que você pode ver neste painel: o servidor não respondeu. Tente de
              novo em instantes.
            </p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="conferir()">
              <i class="pi pi-refresh" aria-hidden="true"></i>Tentar de novo
            </button>
          </div>
        } @else {
          <div class="otz-estado" role="status">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/padlock.svg'" alt="" />
            <p class="otz-estado__titulo" id="sem-acesso-titulo">Nenhuma função liberada</p>
            <p class="otz-estado__texto">
              @if (euService.eu(); as eu) {
                {{ eu.nome }}, nenhuma função deste painel foi liberada para você.
              } @else {
                Nenhuma função deste painel foi liberada para você.
              }
              Peça ao administrador para liberar o que você precisa e confira de novo.
            </p>
            <button class="otz-botao" type="button" (click)="conferir()">
              <i class="pi pi-refresh" aria-hidden="true"></i>Conferir de novo
            </button>
          </div>
        }
      </section>
    </app-tela-entrada>
  `,
})
export class SemAcessoPage {
  protected readonly marca = inject(MarcaService);
  protected readonly auth = inject(AuthService);
  protected readonly euService = inject(EuService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly ilustracoes = ILUSTRACOES;
  // Do clique em conferir até a resposta do /api/eu; sem o botão, não há pedido duplo.
  protected readonly conferindo = signal(false);

  // As permissões valem na hora no servidor: relidas, o guard leva à primeira tela liberada
  conferir(): void {
    if (this.conferindo()) return;
    this.conferindo.set(true);
    this.euService
      .carregar()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        // Antes de navegar: o guard pode devolver a esta mesma tela, que não fica presa no "Conferindo"
        this.conferindo.set(false);
        void this.router.navigateByUrl('/');
      });
  }
}
