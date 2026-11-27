import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { FilaDeCadastros } from '../core/api';
import { mensagemErro } from '../shared/erro';
import { EquipeService } from './equipe.service';
import { rotuloDaFaixa } from './faixas';

// Spec C, C3 (D10): a fila de aprovação da equipe. Lista os clientes pendentes do mais antigo ao mais novo, com a marca de formulário enviado, o resumo e o ritmo da semana. O
// "no máximo 5 aprovados por semana" só avisa aqui: nada trava o botão de aprovar.
@Component({
  selector: 'app-fila-de-cadastros-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .fila__lista {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-md);
      list-style: none;
      margin: 0;
      padding: 0;
    }
    .fila__item {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--otz-space-sm);
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Cadastros para aprovar</h1>
        <p class="otz-cabecalho-pagina__subtitulo">Clientes que criaram a conta e aguardam a equipe, do mais antigo ao mais novo.</p>
      </div>
    </header>

    @if (carregando()) {
      <div class="otz-estado" role="status" aria-busy="true"><p class="otz-estado__titulo">Carregando a fila</p></div>
    } @else if (erro(); as mensagem) {
      <div class="otz-estado" role="alert" data-erro-carga>
        <p class="otz-estado__titulo">Não conseguimos carregar a fila</p>
        <p class="otz-estado__texto">{{ mensagem }}</p>
        <button class="otz-botao otz-botao--secundario" type="button" (click)="carregar()">Tentar de novo</button>
      </div>
    } @else if (fila(); as f) {
      <div class="otz-mensagem" [class.otz-mensagem--aviso]="f.aprovados_na_semana >= 5" [class.otz-mensagem--info]="f.aprovados_na_semana < 5" role="status" data-ritmo>
        <i class="pi pi-info-circle" aria-hidden="true"></i>
        <span>
          {{ f.aprovados_na_semana }} aprovado(s) nos últimos 7 dias.
          @if (f.aprovados_na_semana >= 5) {
            O combinado é no máximo 5 por semana: é só um aviso, a decisão é da equipe.
          }
        </span>
      </div>
      @if (!f.cadastros.length) {
        <div class="otz-estado" data-vazia><p class="otz-estado__titulo">Nenhum cadastro esperando</p></div>
      } @else {
        <section class="otz-card" aria-label="Cadastros pendentes">
          <ul class="fila__lista">
            @for (c of f.cadastros; track c.id) {
              <li class="fila__item" data-cadastro [attr.data-id]="c.id">
                <strong>{{ c.formulario.resumo.nome_da_clinica || c.nome }}</strong>
                <span>{{ c.formulario.resumo.cidade || 'sem cidade' }}</span>
                @if (c.formulario.estado === 'enviado') {
                  <span class="otz-tag otz-tag--sucesso" data-enviado>Formulário enviado</span>
                } @else if (c.formulario.estado === 'rascunho') {
                  <span class="otz-tag otz-tag--externo" data-rascunho>Em preenchimento</span>
                } @else {
                  <span class="otz-tag otz-tag--neutra" data-sem-formulario>Sem formulário</span>
                }
                @if (c.formulario.resumo.conversas_por_dia) {
                  <span class="otz-tag otz-tag--neutra" [class.otz-tag--erro]="c.abaixo_do_criterio" data-faixa>
                    {{ rotulo(c.formulario.resumo.conversas_por_dia) }} conversas/dia
                  </span>
                }
                <span class="otz-tag" [class.otz-tag--sucesso]="c.aceites_em_dia" [class.otz-tag--externo]="!c.aceites_em_dia" data-aceites>
                  {{ c.aceites_em_dia ? 'Aceites em dia' : 'Aceites pendentes' }}
                </span>
                <span class="otz-campo__apoio">{{ c.criado_em }}</span>
                <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/cadastros', c.id]" data-abrir>Abrir ficha</a>
              </li>
            }
          </ul>
        </section>
      }
    }
  `,
})
export class FilaDeCadastrosPage {
  private readonly servico = inject(EquipeService);
  protected readonly fila = signal<FilaDeCadastros | null>(null);
  protected readonly carregando = signal(true);
  protected readonly erro = signal<string | null>(null);

  constructor() {
    this.carregar();
  }

  protected rotulo(faixa: string): string {
    return rotuloDaFaixa(faixa);
  }

  protected carregar(): void {
    this.carregando.set(true);
    this.erro.set(null);
    this.servico.cadastros().subscribe({
      next: (f) => {
        this.fila.set(f);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        this.carregando.set(false);
        this.erro.set(mensagemErro(e, 'Tente de novo em instantes.'));
      },
    });
  }
}
