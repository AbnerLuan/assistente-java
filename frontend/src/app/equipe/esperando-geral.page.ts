import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { interval } from 'rxjs';
import { minutosDeEspera, textoDeEspera, urgenciaDaEspera, Urgencia } from '../atendimento/espera';
import { nomeDoCliente } from '../core/nome-do-cliente';
import { AtualizacaoComponent } from '../shared/atualizacao';
import { ConversaEsperando, EsperandoGeralService, INTERVALO_ESPERANDO_GERAL_MS } from './esperando-geral.service';

// O limite do alerta de espera (minutos) é o do número, que fica na configuração de cada cliente e não sai nesta fila (só contagens e nomes): a cor segue o padrão de 10 minutos
const LIMIAR_MIN = 10;

// Spec O, O4 (CAO4.1): "Esperando a equipe (todos os clientes)" no menu geral. Uma fila só, com o nome do cliente em cada linha (o que a equipe precisa ver de manhã); "Abrir" leva à conversa na aba
// Conversas da ficha do cliente certo. Só o administrador da equipe (o servidor responde 403 aos demais).
@Component({
  selector: 'app-esperando-geral-page',
  imports: [RouterLink, AtualizacaoComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .esperando-geral__clientes {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
      margin: 0;
      padding: 0;
      list-style: none;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>Esperando a equipe (todos os clientes)</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Conversas que a IA ou o sistema passou para a equipe e que ninguém respondeu ainda, de todos os clientes, a espera mais longa primeiro. Aparecem só o nome do cliente, o nome do contato e há
          quanto tempo ele espera.
        </p>
        <p class="otz-cabecalho-pagina__subtitulo" data-nota-definicao>
          Só conta conversa que foi passada para a equipe e ainda não teve resposta dela: é o mesmo número do menu, do Início de cada cliente e da lista de Clientes. Quem está só sem resposta (a
          última mensagem é do contato) aparece como "Sem resposta agora" na Visão geral, que é outro indicador. A conta de demonstração fica aqui só se tiver uma passagem sem resposta.
        </p>
      </div>
    </header>

    @if (servico.fila()) {
      <app-atualizacao [atualizadoEm]="servico.atualizadoEm()" [falhaDesde]="servico.falhaDesde()" />
    }

    @if (servico.carregando() && !servico.fila()) {
      <section class="otz-card" aria-label="Fila de todos os clientes">
        <div class="otz-estado" aria-busy="true"><p class="otz-estado__titulo">Carregando a fila</p></div>
      </section>
    } @else if (servico.erro(); as e) {
      <section class="otz-card" aria-label="Fila de todos os clientes">
        <div class="otz-estado" role="alert" data-erro>
          <p class="otz-estado__titulo">Não conseguimos carregar a fila</p>
          <p class="otz-estado__texto">{{ e }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="servico.carregar()">Tentar de novo</button>
        </div>
      </section>
    } @else if (servico.fila(); as fila) {
      @if (fila.clientes_com_falha > 0) {
        <div class="otz-mensagem otz-mensagem--alerta" role="status" data-clientes-com-falha>
          <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
          <span>{{ fila.clientes_com_falha === 1 ? 'Um cliente não pôde ser lido agora' : fila.clientes_com_falha + ' clientes não puderam ser lidos agora' }}: a fila abaixo pode estar incompleta.</span>
        </div>
      }
      @if (!fila.conversas.length) {
        <section class="otz-card" aria-label="Fila de todos os clientes">
          <div class="otz-estado" data-vazia>
            <p class="otz-estado__titulo">Ninguém esperando a equipe</p>
            <p class="otz-estado__texto">Nenhum cliente tem conversa esperando agora.</p>
          </div>
        </section>
      } @else {
        <section class="otz-card" aria-labelledby="esperando-geral-clientes" data-bloco="clientes">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="esperando-geral-clientes">Por cliente</h2>
            <div class="otz-secao__contadores"><span class="otz-tag otz-tag--neutra" data-total>{{ fila.total }}</span></div>
          </div>
          <ul class="esperando-geral__clientes">
            @for (c of fila.clientes; track c.cliente_id) {
              <li data-cliente-com-fila [attr.data-cliente]="c.cliente_id">
                <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/clientes', c.cliente_id, 'conversas']" [queryParams]="{ estado: 'aguardando' }">
                  {{ nomeDoCliente({ id: c.cliente_id, nome: c.nome }) }} · {{ c.total }}
                </a>
              </li>
            }
          </ul>
        </section>

        <section class="otz-card" aria-labelledby="esperando-geral-conversas" data-bloco="conversas">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="esperando-geral-conversas">Conversas</h2></div>
          <div class="otz-tabela-rolagem">
            <table class="otz-tabela otz-tabela--compacta" aria-label="Conversas esperando a equipe, de todos os clientes">
              <thead>
                <tr>
                  <th scope="col">Cliente</th>
                  <th scope="col">Contato</th>
                  <th scope="col">Número</th>
                  <th scope="col">Esperando há</th>
                  <th scope="col"><span class="otz-sr-only">Ações</span></th>
                </tr>
              </thead>
              <tbody>
                @for (c of fila.conversas; track c.cliente_id + '-' + c.conversa_id) {
                  <tr data-conversa [attr.data-cliente]="c.cliente_id">
                    <td data-cliente-da-linha>{{ nomeDoCliente({ id: c.cliente_id, nome: c.cliente_nome }) }}</td>
                    <td>{{ c.nome || 'Sem nome' }}</td>
                    <td>{{ c.numero_apelido }}</td>
                    <td>
                      @if (espera(c); as e) {
                        <span class="otz-tag otz-tag--pequena" [class]="classeEspera[e.urgencia]" [attr.data-urgencia]="e.urgencia">
                          <i class="pi pi-clock" aria-hidden="true"></i>{{ e.texto }}
                        </span>
                      } @else {
                        —
                      }
                    </td>
                    <td>
                      <a class="otz-botao otz-botao--secundario" data-acao="abrir" [routerLink]="['/equipe/clientes', c.cliente_id, 'conversas', c.conversa_id]"
                        [attr.aria-label]="'Abrir a conversa de ' + (c.nome || 'contato sem nome') + ' na ficha de ' + nomeDoCliente({ id: c.cliente_id, nome: c.cliente_nome })">Abrir</a>
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </section>
      }
    }
  `,
})
export class EsperandoGeralPage {
  protected readonly servico = inject(EsperandoGeralService);
  protected readonly nomeDoCliente = nomeDoCliente;
  private readonly agora = signal(Date.now());
  protected readonly classeEspera: Record<Urgencia, string> = {
    neutra: 'otz-tag--externo',
    alerta: 'otz-tag--andamento',
    erro: 'otz-tag--erro',
  };

  constructor() {
    this.servico.carregar();
    // Só enquanto a tela está aberta: o takeUntilDestroyed para a atualização ao sair dela
    interval(INTERVALO_ESPERANDO_GERAL_MS)
      .pipe(takeUntilDestroyed())
      .subscribe(() => {
        this.agora.set(Date.now());
        this.servico.carregar(true);
      });
  }

  protected espera(c: ConversaEsperando): { texto: string; urgencia: Urgencia } | null {
    const minutos = minutosDeEspera(c.desde, this.agora());
    return minutos === null ? null : { texto: textoDeEspera(minutos), urgencia: urgenciaDaEspera(minutos, LIMIAR_MIN) };
  }
}
