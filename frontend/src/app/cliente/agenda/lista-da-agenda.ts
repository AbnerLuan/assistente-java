import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { BloqueioOut, CompromissoOut } from './agenda.tipos';
import { PedidoDeAcao, ROTULO_DA_ACAO, acoesEmOrdem } from './acoes-do-compromisso';
import { CartaoDoCompromisso, descricaoDoCompromisso } from './cartao-do-compromisso';
import { minutosDe, pedacoDoBloqueio, pedacoDoCompromisso, rotuloDoDia, horaDe } from './posicao-na-grade';

interface ItemDaLista {
  hora: number;
  compromisso: CompromissoOut | null;
  bloqueio: BloqueioOut | null;
  textoDoBloqueio: string;
}
interface DiaDaLista {
  data: string;
  titulo: string;
  itens: ItemDaLista[];
}

// A visão Lista (spec AG3, DAG3.15): compromissos e bloqueios do período, agrupados por dia, em ordem de horário, com todas as ações. É o padrão no
// celular e a alternativa acessível à grade: cada cartão é um botão, cada ação é um botão com nome completo, e a ordem do Tab é a do horário.
@Component({
  selector: 'app-lista-da-agenda',
  imports: [CartaoDoCompromisso, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./cal-lista.css', './cal-bloqueio.css'],
  template: `
    <div class="cal-lista" data-lista>
      @for (dia of dias(); track dia.data) {
        <section class="cal-lista__dia" [attr.aria-labelledby]="'cal-dia-' + dia.data" [attr.data-dia]="dia.data">
          <h2 class="cal-lista__titulo" [id]="'cal-dia-' + dia.data">{{ dia.titulo }}</h2>
          <ul class="cal-lista__itens">
            @for (item of dia.itens; track $index) {
              <li class="cal-lista__item">
                @if (item.compromisso; as c) {
                  <app-cartao-do-compromisso [c]="c" [mostrarQuem]="true" (abrir)="abrirCompromisso.emit({ compromisso: c, evento: $event })" />
                  <div class="cal-lista__acoes" role="group" [attr.aria-label]="'Ações de ' + descricao(c)">
                    @for (a of acoesDe(c); track a) {
                      @if (podeEditar()) {
                      <button
                        type="button"
                        class="otz-botao otz-botao--secundario cliente-alvo"
                        [class.otz-botao--perigo]="rotulos[a].perigo"
                        [attr.data-acao]="a"
                        [attr.aria-label]="rotulos[a].rotulo + ': ' + descricao(c)"
                        (click)="acao.emit({ compromissoId: c.id, acao: a })"
                      >
                        <i class="pi" [class]="'pi ' + rotulos[a].icone" aria-hidden="true"></i>{{ rotulos[a].rotulo }}
                      </button>
                      }
                    }
                    @if (podeAbrirConversa() && c.contato.conversa_id !== null) {
                      <a
                        class="otz-botao otz-botao--secundario cliente-alvo"
                        [routerLink]="['/cliente/conversas', c.contato.conversa_id]"
                        data-abrir-conversa
                        [attr.aria-label]="'Abrir a conversa com ' + c.contato.nome"
                        >Abrir a conversa</a
                      >
                    }
                  </div>
                } @else if (item.bloqueio; as b) {
                  @if (podeEditar()) {
                    <button
                      type="button"
                      class="cal-bloqueio cal-bloqueio--lista"
                      [attr.data-bloqueio]="b.id"
                      [attr.aria-label]="item.textoDoBloqueio + '. Abrir para remover o bloqueio'"
                      (click)="abrirBloqueio.emit({ bloqueio: b, evento: $event })"
                    >
                      <span aria-hidden="true">{{ item.textoDoBloqueio }}</span>
                    </button>
                  } @else {
                    <div class="cal-bloqueio cal-bloqueio--lista" role="img" [attr.data-bloqueio]="b.id" [attr.aria-label]="item.textoDoBloqueio">
                      <span aria-hidden="true">{{ item.textoDoBloqueio }}</span>
                    </div>
                  }
                }
              </li>
            }
          </ul>
        </section>
      } @empty {
        <p class="otz-kpi__referencia" data-lista-vazia>Nada marcado neste período.</p>
      }
    </div>
  `,
})
export class ListaDaAgenda {
  readonly datas = input.required<string[]>();
  readonly hoje = input.required<string>();
  readonly compromissos = input.required<CompromissoOut[]>();
  readonly bloqueios = input.required<BloqueioOut[]>();
  readonly recursos = input<{ id: number; nome: string }[]>([]);
  readonly podeAbrirConversa = input(false);
  // Sem agenda editar a Lista só mostra
  readonly podeEditar = input(true);

  readonly abrirCompromisso = output<{ compromisso: CompromissoOut; evento: MouseEvent }>();
  readonly abrirBloqueio = output<{ bloqueio: BloqueioOut; evento: MouseEvent }>();
  readonly acao = output<PedidoDeAcao>();

  protected readonly rotulos = ROTULO_DA_ACAO;
  protected readonly descricao = descricaoDoCompromisso;

  protected acoesDe(c: CompromissoOut) {
    return acoesEmOrdem(c.acoes);
  }

  protected readonly dias = computed<DiaDaLista[]>(() => {
    const saida: DiaDaLista[] = [];
    for (const data of this.datas()) {
      const itens: ItemDaLista[] = [];
      for (const c of this.compromissos()) {
        // Compromisso que cruza a meia-noite também aparece no dia seguinte (a partir de 00:00)
        const pedaco = pedacoDoCompromisso(c, data);
        if (pedaco) itens.push({ hora: c.data_local === data ? minutosDe(c.hora_local) : pedaco.inicio, compromisso: c, bloqueio: null, textoDoBloqueio: '' });
      }
      for (const b of this.bloqueios()) {
        const p = pedacoDoBloqueio(b, data);
        if (!p) continue;
        const inteiro = p.inicio === 0 && p.fim >= 23 * 60 + 59;
        const quando = inteiro ? 'dia inteiro' : `${horaDe(p.inicio)} a ${horaDe(p.fim)}`;
        const de = b.recurso_id === null ? 'agenda toda' : (this.recursos().find((r) => r.id === b.recurso_id)?.nome ?? '');
        const texto = `Bloqueado, ${quando}${de ? `, ${de}` : ''}${b.motivo ? `, ${b.motivo}` : ''}`;
        itens.push({ hora: p.inicio, compromisso: null, bloqueio: b, textoDoBloqueio: texto });
      }
      if (!itens.length) continue;
      itens.sort((a, b) => a.hora - b.hora || (a.compromisso?.id ?? 0) - (b.compromisso?.id ?? 0));
      saida.push({ data, titulo: rotuloDoDia(data, this.hoje()), itens });
    }
    return saida;
  });
}
