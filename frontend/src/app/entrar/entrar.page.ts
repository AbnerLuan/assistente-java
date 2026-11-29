import { ChangeDetectionStrategy, Component, DOCUMENT, inject } from '@angular/core';
import { Router } from '@angular/router';
import { AuthService, MOTIVO_OUTRO_PAINEL } from '../core/auth.service';
import { MarcaService } from '../core/marca.service';
import { TelaEntrada } from '../shared/entrada/tela-entrada';

// Spec 09: o outro painel abre /admin/entrar#passe=<passe>. O passe vale 60 s e uma vez só.
@Component({
  selector: 'app-entrar-page',
  imports: [TelaEntrada],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-tela-entrada
      titulo="Entrar pelo outro painel"
      subtitulo="Você chega aqui pelo link do outro painel e entra sem digitar a senha."
    >
      <section class="otz-card" aria-labelledby="entrar-marca">
        <div class="otz-secao__cabecalho">
          <p class="otz-secao__titulo" id="entrar-marca" data-marca>{{ marca.nome() }}</p>
          <span class="otz-tag otz-tag--andamento otz-tag--pequena">
            <i class="pi pi-spinner" aria-hidden="true"></i>Entrando
          </span>
        </div>
        <div class="otz-estado" role="status" aria-busy="true">
          <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>
          <p class="otz-estado__texto">Entrando pelo outro painel…</p>
        </div>
      </section>
    </app-tela-entrada>
  `,
})
export class EntrarPage {
  protected readonly marca = inject(MarcaService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  constructor() {
    const documento = inject(DOCUMENT);
    const passe = lerPasse(documento.location.hash);
    // Antes de qualquer pedido: o passe não fica na barra de endereço, no histórico, numa aba
    // duplicada nem num F5.
    const janela = documento.defaultView;
    janela?.history.replaceState(
      janela.history.state,
      '',
      documento.location.pathname + documento.location.search,
    );
    if (!passe) {
      this.falhar();
      return;
    }
    this.auth.trocarPasse(passe).subscribe({
      next: () => void this.router.navigateByUrl('/'),
      error: () => this.falhar(),
    });
  }

  private falhar(): void {
    void this.router.navigate(['/login'], { queryParams: { motivo: MOTIVO_OUTRO_PAINEL } });
  }
}

// "#passe=abc" (com ou sem outros parâmetros junto) → "abc"; vazio ou ausente → null.
function lerPasse(fragmento: string): string | null {
  const passe = new URLSearchParams(fragmento.replace(/^#/, '')).get('passe')?.trim();
  return passe ? passe : null;
}
