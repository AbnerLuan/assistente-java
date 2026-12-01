import { ChangeDetectionStrategy, Component, inject, output, signal } from '@angular/core';
import { AgendaConfigService } from './agenda-config.service';
import { mensagemErro } from '../../shared/erro';

// "Sugerir a partir da base da IA" (spec AG2, DAG2.11): pede os nomes, mostra com caixas de marcar e devolve os escolhidos. Nunca grava.
@Component({
  selector: 'app-sugestao-de-servicos',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css'],
  template: `
    @if (semServicosNaBase()) {
      <p class="otz-kpi__referencia" data-sem-base>A base da IA ainda não tem a seção Serviços e preços.</p>
    } @else {
      <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-sugerir [disabled]="pedindo()" (click)="pedir()">
        {{ pedindo() ? 'Procurando…' : 'Sugerir a partir da base da IA' }}
      </button>
    }
    @if (erro(); as mensagem) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="sugestao">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
      </div>
    }
    @if (nomes(); as lista) {
      <div class="agenda-dialogo" role="group" aria-labelledby="ag-sugestao-titulo" data-sugestao>
        <h3 class="otz-secao__titulo" id="ag-sugestao-titulo">Serviços encontrados na base da IA</h3>
        @if (lista.length === 0) {
          <p class="otz-kpi__referencia" data-sugestao-vazia>Nenhum serviço novo encontrado.</p>
        }
        @for (n of lista; track n) {
          <label class="agenda-opcao">
            <input type="checkbox" [checked]="marcados().includes(n)" (change)="alternar(n, $any($event.target).checked)" />
            <span>{{ n }}</span>
          </label>
        }
        <p class="otz-kpi__referencia">Você preenche a duração de cada um antes de salvar.</p>
        <div class="cliente-acoes">
          @if (lista.length > 0) {
            <button type="button" class="otz-botao cliente-alvo" data-usar-sugestao [disabled]="marcados().length === 0" (click)="usar()">
              Adicionar os marcados
            </button>
          }
          <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-fechar-sugestao (click)="fechar()">Fechar</button>
        </div>
      </div>
    }
  `,
})
export class SugestaoDeServicos {
  private readonly servico = inject(AgendaConfigService);

  readonly escolhidos = output<string[]>();

  protected readonly pedindo = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly nomes = signal<string[] | null>(null);
  protected readonly marcados = signal<string[]>([]);
  protected readonly semServicosNaBase = signal(false);
  // Pedido que ficou sem resposta ao fechar: a resposta tardia não reabre o painel
  private pedido = 0;

  protected pedir(): void {
    if (this.pedindo()) return;
    const meu = ++this.pedido;
    this.pedindo.set(true);
    this.erro.set(null);
    this.servico.sugerir().subscribe({
      next: (r) => {
        if (meu !== this.pedido) return;
        this.pedindo.set(false);
        if (r.motivo === 'sem_servicos_na_base') {
          this.semServicosNaBase.set(true);
          this.nomes.set(null);
          return;
        }
        this.nomes.set(r.nomes);
        this.marcados.set([...r.nomes]);
      },
      error: (e: unknown) => {
        if (meu !== this.pedido) return;
        this.pedindo.set(false);
        this.erro.set(mensagemErro(e, 'Não deu para sugerir agora. Digite os serviços ou tente de novo.'));
      },
    });
  }

  protected alternar(nome: string, ligado: boolean): void {
    this.marcados.update((l) => (ligado ? [...l, nome] : l.filter((x) => x !== nome)));
  }

  protected usar(): void {
    const lista = this.nomes() ?? [];
    this.escolhidos.emit(lista.filter((n) => this.marcados().includes(n)));
    this.fechar();
  }

  protected fechar(): void {
    this.pedido++;
    this.pedindo.set(false);
    this.nomes.set(null);
    this.marcados.set([]);
  }
}
