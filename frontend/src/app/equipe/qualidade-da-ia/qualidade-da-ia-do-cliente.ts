import { ChangeDetectionStrategy, Component, OnInit, computed, effect, inject, input, signal, untracked, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SombraPage } from '../../atendimento/sombra.page';
import { CONTEXTO_DA_SOMBRA, ContextoDaSombra } from '../../atendimento/contexto-da-sombra';
import { SombraService } from '../../atendimento/sombra.service';
import { ROTULO_MODO } from '../../atendimento/atendimento.service';
import { ModoAtendimento } from '../../core/api';
import { nomeDoCliente } from '../../core/nome-do-cliente';
import { Confirmacao } from '../../shared/confirmacao';
import { AbasDaFicha } from '../abas-da-ficha';
import { EquipeService } from '../equipe.service';
import { AcessoNaFicha } from './acesso-na-ficha';
import { QualidadeDaIaService } from './qualidade-da-ia.service';
import { agoraNoFuso, diaEMes } from '../../cliente/estado-da-ia';

// Os modos em que o número responde aos contatos de verdade
const MODOS_QUE_RESPONDEM: ModoAtendimento[] = ['ia_primeiro', 'humano_primeiro', 'so_fora_do_horario'];
const MOTIVO_MINIMO = 3;
const MOTIVO_MAXIMO = 500;

// Spec O, O2: o conteúdo da aba Qualidade da IA da ficha de UM cliente (a página recria este componente ao trocar o cliente da rota, e o acesso do antigo se encerra). É a tela de Sugestões da IA de sempre (SombraPage), composta com o contexto do cliente: os pedidos vão pelo acesso da
// equipe da F4 (auditado, `ver` ao entrar); avaliar e mudar o modo pedem o acesso de editar, com motivo. O isolamento segue no banco: o servidor só devolve as linhas do cliente do acesso.
@Component({
  selector: 'app-qualidade-da-ia-do-cliente',
  imports: [RouterLink, AbasDaFicha, SombraPage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // O AcessoNaFicha vem do pai da ficha (FichaDoClienteRaiz): um acesso por visita, não por aba (spec U5 lote 3, U7)
  providers: [
    QualidadeDaIaService,
    SombraService,
    {
      provide: CONTEXTO_DA_SOMBRA,
      useFactory: (): ContextoDaSombra => {
        const acesso = inject(AcessoNaFicha);
        const dados = inject(QualidadeDaIaService);
        return {
          clienteId: acesso.clienteId,
          httpContext: () => acesso.httpContext(),
          numeros: dados.numeros,
          podeEditar: computed(() => acesso.modo() === 'editar'),
        };
      },
    },
  ],
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .qia__numeros {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-sm);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .qia__numero {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--otz-space-md);
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>Qualidade da IA</h1>
        <p class="otz-cabecalho-pagina__subtitulo" data-cliente>{{ nomeDoCliente(cliente()) }}</p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/clientes', clienteId()]">Voltar à ficha</a>
      </div>
    </header>

    <app-abas-da-ficha [clienteId]="clienteId()" />

    @if (acesso.erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-acesso>
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    } @else if (acesso.encerrado()) {
      <div class="otz-mensagem otz-mensagem--alerta" role="alert" data-acesso-encerrado>
        <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>Acesso encerrado. Reabra a aba para continuar.</span>
      </div>
    } @else if (acesso.modo(); as modo) {
      <section class="otz-card" aria-label="Acesso da equipe a este cliente" data-acesso [attr.data-modo]="modo">
        @if (modo === 'ver') {
          <p data-texto-acesso>
            Você está vendo este cliente só para leitura. A abertura fica registrada na auditoria dele. Para avaliar sugestões ou mudar o modo de um número, passe a editar.
          </p>
          @if (!pedindo()) {
            <div class="otz-secao__acoes">
              <button type="button" class="otz-botao" data-acao="passar-a-editar" (click)="pedindo.set(true)">Passar a editar</button>
            </div>
          } @else {
            <form class="otz-grade" novalidate (submit)="$event.preventDefault(); editar()" data-form-editar>
              <p class="otz-campo__ajuda">
                Editar abre um acesso novo, registrado na auditoria do cliente com o seu nome e o motivo; cada mudança também fica registrada.
              </p>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="qia-motivo">Motivo (de {{ minimo }} a {{ maximo }} caracteres)</label>
                <textarea class="otz-campo__controle" id="qia-motivo" rows="2" data-motivo [maxLength]="maximo" [value]="motivo()"
                  (input)="motivo.set($any($event.target).value)"></textarea>
              </div>
              @if (acesso.erroAoEditar(); as e) {
                <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-editar>
                  <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
                </div>
              }
              <div class="otz-secao__acoes">
                <button type="submit" class="otz-botao" data-acao="confirmar-editar" [disabled]="!motivoValido() || acesso.passando()">Passar a editar</button>
                <button type="button" class="otz-botao otz-botao--secundario" data-acao="cancelar-editar" (click)="cancelar()">Cancelar</button>
              </div>
            </form>
          }
        } @else {
          <p data-texto-acesso>Você está editando este cliente. Cada mudança fica registrada na auditoria dele. O acesso se encerra ao sair desta aba.</p>
        }
      </section>

      <section class="otz-card" aria-labelledby="qia-semana" data-bloco="semana">
        <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="qia-semana">Avaliações da semana</h2></div>
        @if (dados.semana(); as s) {
          <div class="otz-kpi-faixa">
            <article class="otz-kpi otz-kpi--compacto">
              <span class="otz-kpi__rotulo">Boas</span>
              <span class="otz-kpi__valor otz-num" data-semana="boa">{{ s.boa }}</span>
            </article>
            <article class="otz-kpi otz-kpi--compacto">
              <span class="otz-kpi__rotulo">Aceitáveis</span>
              <span class="otz-kpi__valor otz-num" data-semana="aceitavel">{{ s.aceitavel }}</span>
            </article>
            <article class="otz-kpi otz-kpi--compacto">
              <span class="otz-kpi__rotulo">Ruins</span>
              <span class="otz-kpi__valor otz-num" data-semana="ruim">{{ s.ruim }}</span>
            </article>
          </div>
          <p class="otz-campo__ajuda">Últimos 7 dias, em todos os números do cliente: {{ s.avaliadas }} de {{ s.total }} sugestões avaliadas.</p>
        } @else {
          <p data-sem-semana>Sem dados da semana.</p>
        }
      </section>

      <section class="otz-card" aria-labelledby="qia-modo" data-bloco="modo">
        <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="qia-modo">Modo acompanhado dos números</h2></div>
        <p class="otz-campo__ajuda">
          No modo acompanhado (sombra) a IA sugere o que faria, ao lado do que a pessoa respondeu, e nada é enviado ao contato. Ligar tira o número do modo em que ele está; desligar o deixa
          em "IA pausada".
        </p>
        @if (dados.erro(); as e) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-modo>
            <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
          </div>
        }
        @if (dados.numeros().length) {
          <ul class="qia__numeros" data-numeros>
            @for (n of dados.numeros(); track n.id) {
              <li class="qia__numero" [attr.data-numero]="n.id">
                <strong>{{ n.apelido }}</strong>
                <span data-modo-do-numero>{{ rotuloDoModo(dados.modos()[n.id]) }}</span>
                @if (dados.modos()[n.id] === 'sombra' && terminoDoNumero(n.id); as termino) {
                  <span class="otz-campo__ajuda" data-termino>{{ termino }}</span>
                }
                @if (dados.modos()[n.id] === 'sombra') {
                  <button type="button" class="otz-botao otz-botao--secundario" data-acao="desligar-modo" [disabled]="!podeEditar() || dados.salvando() !== null"
                    (click)="mudar(n.id, n.apelido, 'desligado')">Desligar o modo acompanhado</button>
                } @else if (dados.modos()[n.id]) {
                  <button type="button" class="otz-botao" data-acao="ligar-modo" [disabled]="!podeEditar() || dados.salvando() !== null"
                    (click)="mudar(n.id, n.apelido, 'sombra')">Ligar o modo acompanhado</button>
                }
              </li>
            }
          </ul>
          @if (!podeEditar()) {
            <p class="otz-campo__ajuda" data-dica-editar>Passe a editar para ligar ou desligar.</p>
          }
        } @else {
          <p data-sem-numeros>Este cliente não tem números.</p>
        }
      </section>

      <app-sombra-page />
    } @else {
      <p role="status" data-abrindo>Abrindo o acesso ao cliente…</p>
    }
  `,
})
export class QualidadeDaIaDoCliente {
  protected readonly acesso = inject(AcessoNaFicha);
  protected readonly dados = inject(QualidadeDaIaService);
  private readonly sombra = inject(SombraService);
  private readonly confirmacao = inject(Confirmacao);
  private readonly equipe = inject(EquipeService);
  readonly clienteId = input.required<number>();
  private readonly sombraPage = viewChild(SombraPage);

  protected readonly nomeDoCliente = nomeDoCliente;
  protected readonly cliente = signal<{ id: number; nome: string } | null>(null);
  protected readonly minimo = MOTIVO_MINIMO;
  protected readonly maximo = MOTIVO_MAXIMO;
  protected readonly pedindo = signal(false);
  protected readonly motivo = signal('');
  protected readonly podeEditar = computed(() => this.acesso.modo() === 'editar');
  protected readonly motivoValido = computed(() => {
    const t = [...this.motivo().trim()].length;
    return t >= MOTIVO_MINIMO && t <= MOTIVO_MAXIMO;
  });

  constructor() {
    // Com o acesso aberto, carrega os números e o resumo da semana; a cada resumo da lista (avaliação nova) a semana se atualiza
    let carregou = false;
    effect(() => {
      if (this.acesso.modo() === null) return;
      untracked(() => {
        if (!carregou) {
          carregou = true;
          this.dados.carregarNumeros();
        }
      });
    });
    effect(() => {
      this.sombra.resumo();
      if (this.acesso.modo() !== null) untracked(() => this.dados.carregarSemana());
    });
  }

  ngOnInit(): void {
    this.equipe.ficha(this.clienteId()).subscribe({ next: (f) => this.cliente.set(f.cliente), error: () => undefined });
    this.acesso.abrir(this.clienteId());
  }

  // Spec 37, D3: a nota digitada e não gravada da tela de Sugestões vale para quem sai da aba
  alteracoesPendentes(): boolean {
    return this.sombraPage()?.alteracoesPendentes() ?? false;
  }

  // Spec X lote 3 (DXL3.2): "termina em dd/mm" enquanto vale, "venceu em dd/mm" depois (o modo não muda sozinho)
  protected terminoDoNumero(numeroId: number): string | null {
    const ate = this.dados.termino()[numeroId];
    const data = diaEMes(ate);
    if (!ate || !data) return null;
    return ate > agoraNoFuso('America/Sao_Paulo') ? `termina em ${data}` : `venceu em ${data}`;
  }

  protected rotuloDoModo(modo: ModoAtendimento | undefined): string {
    if (!modo) return 'Carregando…';
    return modo === 'sombra' ? 'Acompanhado (sombra)' : ROTULO_MODO[modo];
  }

  protected editar(): void {
    if (!this.motivoValido()) return;
    this.acesso.passarParaEditar(this.motivo().trim(), () => {
      this.pedindo.set(false);
      this.motivo.set('');
    });
  }

  protected cancelar(): void {
    this.pedindo.set(false);
    this.motivo.set('');
  }

  protected mudar(numeroId: number, apelido: string, modo: ModoAtendimento): void {
    const ligar = modo === 'sombra';
    const atual = this.dados.modos()[numeroId];
    const respondendo = !!atual && MODOS_QUE_RESPONDEM.includes(atual);
    const nomeDoAtual = atual ? ROTULO_MODO[atual] : 'modo atual';
    this.confirmacao
      .perguntar({
        titulo: ligar ? 'Ligar o modo acompanhado?' : 'Desligar o modo acompanhado?',
        mensagem: ligar
          ? respondendo
            ? `O número ${apelido} está respondendo aos contatos (${nomeDoAtual}); passará a só sugerir, sem responder. A mudança fica registrada na auditoria do cliente.`
            : `O número ${apelido} está em "${nomeDoAtual}" e passa a só sugerir, sem responder ao contato. A mudança fica registrada na auditoria do cliente.`
          : `O número ${apelido} sai do modo acompanhado e fica em "IA pausada": a IA não sugere nem responde. A mudança fica registrada na auditoria do cliente.`,
        confirmar: ligar ? 'Ligar' : 'Desligar',
        perigo: ligar ? respondendo : true,
      })
      .subscribe((sim) => {
        if (sim) this.dados.definirModo(numeroId, modo);
      });
  }
}
