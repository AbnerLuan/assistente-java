import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { mensagemErro } from '../../shared/erro';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { NumerosService } from '../../numeros/numeros.service';
import { SeletorDeNumero } from '../seletor-de-numero';
import { ItemDoRelatorio, RelatoriosService } from './relatorios.service';

const DIAS_DO_PADRAO = 30;

function iso(data: Date): string {
  const mes = String(data.getMonth() + 1).padStart(2, '0');
  const dia = String(data.getDate()).padStart(2, '0');
  return `${data.getFullYear()}-${mes}-${dia}`;
}

// "2026-10-14" -> "14/10/2026"
export function dataLegivel(texto: string): string {
  const [ano, mes, dia] = texto.split('-');
  return ano && mes && dia ? `${dia}/${mes}/${ano}` : texto;
}

// Os relatórios do cliente (spec R, R1): a lista dos emitidos (os marcos do teste, o mensal e os de período livre) e o seletor de período da prévia.
@Component({
  selector: 'app-relatorios-do-cliente',
  imports: [RouterLink, SeletorDeNumero],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './relatorios.css',
  template: `
    <div class="cliente-cabecalho">
      <h1 class="otz-cabecalho-pagina__titulo">Relatórios</h1>
    </div>

    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="relatorios">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
      </div>
    }

    <section class="otz-card relatorios-periodo" aria-labelledby="periodo-titulo" data-periodo>
      <h2 class="otz-card__titulo" id="periodo-titulo">Ver um período</h2>
      <div class="relatorios-periodo__campos">
        <label class="otz-campo">
          <span class="otz-campo__rotulo">De</span>
          <input
            class="otz-campo__controle cliente-alvo"
            type="date"
            name="desde"
            [value]="desde()"
            (input)="desde.set(valor($event))"
            data-campo="desde"
          />
        </label>
        <label class="otz-campo">
          <span class="otz-campo__rotulo">Até</span>
          <input
            class="otz-campo__controle cliente-alvo"
            type="date"
            name="ate"
            [value]="ate()"
            (input)="ate.set(valor($event))"
            data-campo="ate"
          />
        </label>
        <app-seletor-de-numero
          [numeros]="numeros.lista()"
          [valor]="numeroEscolhido()"
          [comTodos]="true"
          idDoCampo="relatorios-numero"
          (escolher)="numeroEscolhido.set($event)"
        />
        <button
          type="button"
          class="otz-botao otz-botao--primario cliente-alvo"
          [disabled]="!desde() || !ate()"
          (click)="verPrevia()"
          data-acao="previa"
        >
          Ver prévia
        </button>
      </div>
    </section>

    @if (lista(); as itens) {
      @if (itens.length === 0) {
        <div class="otz-estado" data-vazio>
          <p class="otz-estado__texto">
            Nenhum relatório emitido ainda. Os do teste saem sozinhos nos dias 3, 10 e 20.
          </p>
        </div>
      } @else {
        <ul class="relatorios-lista" data-lista>
          @for (r of itens; track r.id) {
            <li>
              <a
                class="otz-card relatorios-item"
                [routerLink]="['/cliente/relatorios', r.id]"
                [attr.data-relatorio]="r.id"
              >
                <span class="relatorios-item__titulo">{{ r.titulo }}</span>
                <span class="relatorios-item__periodo"
                  >{{ legivel(r.desde) }} a {{ legivel(r.ate) }}</span
                >
              </a>
            </li>
          }
        </ul>
      }
    } @else if (!erro()) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    }
  `,
})
export class RelatoriosPage {
  private readonly service = inject(RelatoriosService);
  private readonly router = inject(Router);
  protected readonly painel = inject(PainelDoClienteService);

  protected readonly numeros = inject(NumerosService);
  // Spec O, O7 (CAO7.3): a prévia soma todos os números ("Todos", nulo) ou mostra só um
  protected readonly numeroEscolhido = signal<number | null>(null);
  protected readonly lista = signal<ItemDoRelatorio[] | null>(null);
  protected readonly erro = signal('');
  // O padrão termina ontem (hoje ainda não fechou). O fuso da instalação não vem do servidor nesta rota: usa o do navegador (decisão em pendencias)
  protected readonly desde = signal(iso(new Date(Date.now() - DIAS_DO_PADRAO * 86_400_000)));
  protected readonly ate = signal(iso(new Date(Date.now() - 86_400_000)));
  protected readonly legivel = dataLegivel;

  constructor() {
    // Sem o item "Meu WhatsApp" no menu (recepção) a pessoa não lê os números: sem seletor
    if (this.painel.temNoMenu('whatsapp')) this.numeros.carregar(true);
    this.service.listar().subscribe({
      next: (itens) => this.lista.set(itens),
      error: (e: unknown) => this.erro.set(mensagemErro(e)),
    });
  }

  protected valor(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected verPrevia(): void {
    void this.router.navigate(['/cliente/relatorios/previa'], {
      queryParams: {
        desde: this.desde(),
        ate: this.ate(),
        ...(this.numeroEscolhido() !== null ? { numero: this.numeroEscolhido() } : {}),
      },
    });
  }
}
