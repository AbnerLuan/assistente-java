import { ChangeDetectionStrategy, Component, ElementRef, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { Router } from '@angular/router';
import { AjudaImports } from '../../shared/ajuda';
import { GLOSSARIO } from '../../shared/ajuda/textos';
import { AcoesNumero, motivoSemExclusao } from '../acoes-numero';
import { ROTULO_STATUS, dicaDoMotivo } from '../numeros.service';
import { NumeroContexto } from './numero-contexto';

// Spec 38: a conexão do número e o que fazer com ela. As ações saíram da linha de Números.
@Component({
  selector: 'app-aba-conexao',
  imports: [DatePipe, AjudaImports],
  providers: [AcoesNumero],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './aba.css',
  template: `
    <section class="otz-card" aria-labelledby="conexao-titulo-glossario">
      <div class="otz-secao__cabecalho">
        <h3 class="otz-secao__titulo" id="conexao-titulo-glossario">Como ler esta tela</h3>
      </div>
      <dl class="aba__glossario" data-glossario>
        @for (g of glossario; track g[0]) {
          <div>
            <dt>{{ g[0] }}</dt>
            <dd>{{ g[1] }}</dd>
          </div>
        }
      </dl>
    </section>

    @if (ctx.numero(); as n) {
      <section class="otz-card" aria-labelledby="conexao-titulo">
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="conexao-titulo">Conexão</h3>
          <div class="otz-secao__contadores">
            <span class="otz-tag" [class]="n.status === 'conectado' ? 'otz-tag--concluido' : n.status === 'conectando' ? 'otz-tag--andamento' : 'otz-tag--erro'" data-conexao>
              {{ rotuloStatus(n.status) }}
            </span>
            @if (n.ativo) {
              <span class="otz-tag otz-tag--concluido otz-tag--pequena" data-ativo>Ativo</span>
            } @else {
              <span class="otz-tag otz-tag--pequena" data-inativo><i class="pi pi-pause" aria-hidden="true"></i>Inativo</span>
            }
          </div>
        </div>
        <div class="aba__secao">
          <p class="aba__nota">
            {{ n.instancia }}
            @if (n.telefone) {
              · {{ n.telefone }}
            } @else {
              · Não pareado
            }
            @if (n.status_em) {
              · desde {{ n.status_em | date: 'dd/MM/yyyy HH:mm' }}
            }
          </p>
          @if (dica(n); as d) {
            <p class="aba__nota" data-dica-motivo>{{ d }}</p>
          }
          @if (n.aviso; as aviso) {
            <div class="otz-mensagem otz-mensagem--alerta" role="status" data-aviso-duplicado>
              <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>{{ aviso }}</span>
            </div>
          }

          @if (ctx.podeEditarNumeros()) {
            @if (acoes.ocupado() === n.id) {
              <p class="aba__nota" aria-busy="true">Aguarde: ação em andamento…</p>
            } @else {
              <div class="aba__linha">
                @if (n.status !== 'conectado') {
                  <button
                    class="otz-botao"
                    type="button"
                    id="conexao-reconectar"
                    data-acao="reconectar"
                    (click)="acoes.reconectar(n, desligado(), botaoReconectar)"
                  >
                    <i class="pi pi-refresh" aria-hidden="true"></i>Reconectar
                  </button>
                }
                @if (n.status === 'conectado' || n.status === 'conectando') {
                  <button class="otz-botao otz-botao--secundario" type="button" data-acao="desconectar" (click)="acoes.desconectar(n)">
                    <i class="pi pi-sign-out" aria-hidden="true"></i>Desconectar
                  </button>
                }
                <button class="otz-botao otz-botao--secundario" type="button" data-acao="ativo" (click)="acoes.alternarAtivo(n)">
                  <i class="pi" [class]="n.ativo ? 'pi-pause' : 'pi-play'" aria-hidden="true"></i
                  >{{ n.ativo ? 'Desativar' : 'Ativar' }}
                </button>
                @if (motivoExcluir(n); as m) {
                  <button class="otz-botao otz-botao--secundario" type="button" disabled [title]="m" data-acao="excluir">
                    <i class="pi pi-trash" aria-hidden="true"></i>Excluir
                  </button>
                } @else {
                  <button class="otz-botao otz-botao--perigo" type="button" data-acao="excluir" (click)="excluir(n)">
                    <i class="pi pi-trash" aria-hidden="true"></i>Excluir
                  </button>
                }
              </div>
              @if (motivoExcluir(n); as m) {
                <p class="aba__nota" data-motivo>{{ m }}</p>
              }
            }
          } @else {
            <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
          }

          <ul class="aba__lista aba__nota" data-explicacao>
            <li><strong>Reconectar</strong>: pede um QR novo; só aparece quando o número não está conectado.</li>
            <li>
              <strong>Desconectar</strong>: tira o número dos aparelhos conectados do WhatsApp; o sistema deixa de
              receber as mensagens até ler o QR de novo.
            </li>
            <li>
              <strong>Desativar</strong>: o sistema ignora tudo o que chegar por este número, mesmo conectado. A
              conexão não muda.
            </li>
            <li><strong>Excluir</strong>: remove o número desta instalação; só sem conversas e fora o principal.</li>
          </ul>
        </div>
      </section>
    } @else {
      <section class="otz-card" aria-label="Conexão">
        <div class="otz-estado">
          <p class="otz-estado__titulo">Sem dados da conexão</p>
          <p class="otz-estado__texto">A lista de números ainda não carregou, ou você não tem acesso a ela.</p>
        </div>
      </section>
    }
  `,
})
export class AbaConexao {
  protected readonly ctx = inject(NumeroContexto);
  protected readonly acoes = inject(AcoesNumero);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly router = inject(Router);

  protected readonly glossario = GLOSSARIO;

  // O QR abre com o aviso "começa desligado" só para o número em modo Desligado.
  protected desligado(): boolean {
    return this.ctx.config()?.modo === 'desligado';
  }

  protected readonly botaoReconectar = (): HTMLElement | null =>
    this.host.nativeElement.querySelector<HTMLElement>('#conexao-reconectar');

  protected rotuloStatus(status: string): string {
    return Object.hasOwn(ROTULO_STATUS, status) ? ROTULO_STATUS[status as keyof typeof ROTULO_STATUS] : status;
  }

  protected dica = dicaDoMotivo;
  protected motivoExcluir = motivoSemExclusao;

  protected excluir(n: Parameters<AcoesNumero['excluir']>[0]): void {
    // O número deixa de existir: a página dele não tem mais o que mostrar
    this.acoes.excluir(n, () => void this.router.navigate(['/numeros']));
  }
}
