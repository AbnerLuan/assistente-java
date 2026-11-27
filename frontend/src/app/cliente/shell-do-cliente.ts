import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { AuthService } from '../core/auth.service';
import { FaixaDaCobrancaService } from './faixa-de-cobranca.service';
import { PainelDoClienteService } from './painel-do-cliente.service';

// Spec P, D10: abaixo de 1024 px a barra fica embaixo (Início, Conversas, Esperando você e Mais); a partir dela, menu lateral com os mesmos itens.
const MEDIA_ESTREITA = '(max-width: 63.999rem)';

interface ItemDaBarra {
  id: 'inicio' | 'conversas' | 'esperando';
  rota: string;
  rotulo: string;
  icone: string;
  exato: boolean;
}

const ITENS: ItemDaBarra[] = [
  { id: 'inicio', rota: '/cliente', rotulo: 'Início', icone: 'pi-home', exato: true },
  {
    id: 'conversas',
    rota: '/cliente/conversas',
    rotulo: 'Conversas',
    icone: 'pi-comments',
    exato: false,
  },
  {
    id: 'esperando',
    rota: '/cliente/esperando',
    rotulo: 'Esperando você',
    icone: 'pi-clock',
    exato: false,
  },
];

// O painel do cliente (spec P, D2 e D10): outro casco do mesmo app, desenhado para 360 px. O topo leva o nome da clínica (o logo vem na P3),
// as faixas empilham em ordem de gravidade, e "Deu Retorno" fica pequeno no rodapé (não é white-label).
@Component({
  selector: 'app-shell-do-cliente',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'cliente-app' },
  styleUrl: './shell-do-cliente.css',
  template: `
    <header class="cliente-topo">
      <p class="cliente-topo__nome" data-clinica>{{ nomeDaClinica() }}</p>
      @if (painel()?.ver_como) {
        <span class="otz-tag otz-tag--novo otz-tag--pequena" data-equipe>
          <i class="pi pi-eye" aria-hidden="true"></i>Equipe Deu Retorno
        </span>
        <button
          type="button"
          class="cliente-link"
          data-telas-da-equipe
          (click)="irParaAsTelasDaEquipe()"
        >
          Telas da equipe
        </button>
      }
    </header>

    @if (faixa(); as f) {
      <div
        class="otz-mensagem cliente-faixa"
        [class.otz-mensagem--alerta]="f.tom === 'alerta'"
        [class.otz-mensagem--erro]="f.tom === 'erro'"
        [class.otz-mensagem--info]="f.tom === 'info'"
        role="status"
        data-faixa="cobranca"
      >
        <i class="pi pi-info-circle" aria-hidden="true"></i>
        <span>{{ f.texto }}</span>
        @if (f.pagar) {
          <a
            class="otz-botao cliente-faixa__acao"
            [href]="f.pagar"
            target="_blank"
            rel="noopener noreferrer"
            >Pagar</a
          >
        }
      </div>
    }

    <div class="cliente-corpo">
      @if (!estreita()) {
        <nav class="cliente-lateral" aria-label="Menu do painel" data-menu="lateral">
          @for (item of itens(); track item.id) {
            <a
              class="cliente-item"
              [routerLink]="item.rota"
              routerLinkActive="cliente-item--ativo"
              [routerLinkActiveOptions]="{ exact: item.exato }"
              [attr.data-item]="item.id"
            >
              <i class="pi" [class]="item.icone" aria-hidden="true"></i>
              <span>{{ item.rotulo }}</span>
              @if (item.id === 'esperando' && aguardando.temFila()) {
                <span class="otz-tag otz-tag--erro otz-tag--pequena" data-contador="esperando">{{
                  aguardando.total()
                }}</span>
              }
            </a>
          }
          @if (temRelatorios()) {
            <a
              class="cliente-item"
              routerLink="/cliente/relatorios"
              routerLinkActive="cliente-item--ativo"
              data-item="relatorios"
            >
              <i class="pi pi-chart-bar" aria-hidden="true"></i><span>Relatórios</span>
            </a>
          }
          <a
            class="cliente-item"
            routerLink="/cliente/conta"
            routerLinkActive="cliente-item--ativo"
            data-item="conta"
          >
            <i class="pi pi-user" aria-hidden="true"></i><span>Minha conta</span>
          </a>
          @if (painel()?.suporte; as s) {
            <a
              class="cliente-item"
              [href]="s.link"
              target="_blank"
              rel="noopener noreferrer"
              data-item="suporte"
            >
              <i class="pi pi-whatsapp" aria-hidden="true"></i><span>Fale com a gente</span>
            </a>
          }
          <button type="button" class="cliente-item" data-item="sair" (click)="auth.sair()">
            <i class="pi pi-sign-out" aria-hidden="true"></i><span>Sair</span>
          </button>
        </nav>
      }
      <main class="cliente-conteudo">
        <router-outlet />
        <p class="cliente-rodape" data-rodape>Deu Retorno</p>
      </main>
    </div>

    @if (estreita()) {
      @if (maisAberto()) {
        <div
          class="cliente-mais"
          id="cliente-mais"
          role="dialog"
          aria-label="Mais opções"
          data-mais
        >
          @if (temRelatorios()) {
            <a
              class="cliente-item"
              routerLink="/cliente/relatorios"
              (click)="maisAberto.set(false)"
              data-item="relatorios"
            >
              <i class="pi pi-chart-bar" aria-hidden="true"></i><span>Relatórios</span>
            </a>
          }
          <a
            class="cliente-item"
            routerLink="/cliente/conta"
            (click)="maisAberto.set(false)"
            data-item="conta"
          >
            <i class="pi pi-user" aria-hidden="true"></i><span>Minha conta</span>
          </a>
          @if (painel()?.suporte; as s) {
            <a
              class="cliente-item"
              [href]="s.link"
              target="_blank"
              rel="noopener noreferrer"
              data-item="suporte"
            >
              <i class="pi pi-whatsapp" aria-hidden="true"></i><span>Fale com a gente</span>
            </a>
          }
          <button type="button" class="cliente-item" data-item="sair" (click)="auth.sair()">
            <i class="pi pi-sign-out" aria-hidden="true"></i><span>Sair</span>
          </button>
        </div>
      }
      <nav class="cliente-barra" aria-label="Menu do painel" data-menu="barra">
        @for (item of itens(); track item.id) {
          <a
            class="cliente-item cliente-item--barra"
            [routerLink]="item.rota"
            routerLinkActive="cliente-item--ativo"
            [routerLinkActiveOptions]="{ exact: item.exato }"
            [attr.data-item]="item.id"
            (click)="maisAberto.set(false)"
          >
            <i class="pi" [class]="item.icone" aria-hidden="true"></i>
            <span>{{ item.rotulo }}</span>
            @if (item.id === 'esperando' && aguardando.temFila()) {
              <span
                class="otz-tag otz-tag--erro otz-tag--pequena cliente-contador"
                data-contador="esperando"
                >{{ aguardando.total() }}</span
              >
            }
          </a>
        }
        <button
          type="button"
          class="cliente-item cliente-item--barra"
          data-item="mais"
          aria-haspopup="true"
          aria-controls="cliente-mais"
          [attr.aria-expanded]="maisAberto()"
          (click)="maisAberto.set(!maisAberto())"
        >
          <i class="pi pi-ellipsis-h" aria-hidden="true"></i><span>Mais</span>
        </button>
      </nav>
    }
  `,
})
export class ShellDoCliente {
  protected readonly auth = inject(AuthService);
  protected readonly aguardando = inject(AguardandoService);
  private readonly painelService = inject(PainelDoClienteService);
  private readonly cobranca = inject(FaixaDaCobrancaService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly painel = this.painelService.painel;
  protected readonly faixa = this.cobranca.faixa;
  protected readonly maisAberto = signal(false);
  protected readonly estreita = signal(true);

  protected readonly nomeDaClinica = computed(() => {
    const c = this.painel()?.cliente;
    return c?.nome_exibicao?.trim() || c?.nome || '';
  });
  // Só o que o servidor diz que existe para esta pessoa (as funções dela)
  // Spec R: "Relatórios" fica fora da barra de baixo (celular): em "Mais" e no menu lateral, só se o servidor o listou (chave ligada e função da pessoa)
  protected readonly temRelatorios = computed(() => this.painelService.temNoMenu('relatorios'));
  protected readonly itens = computed(() =>
    ITENS.filter((i) => this.painelService.temNoMenu(i.id)),
  );

  constructor() {
    this.acompanharALargura();
    this.cobranca.carregar();
    // O contador do "Esperando você" só existe para quem pode ver a fila
    effect(() => {
      const ativo = this.painelService.temNoMenu('esperando');
      untracked(() => this.aguardando.acompanhar(ativo));
    });
    this.destroyRef.onDestroy(() => {
      this.aguardando.acompanhar(false);
      this.cobranca.limpar();
    });
  }

  private acompanharALargura(): void {
    if (typeof matchMedia !== 'function') return;
    const consulta = matchMedia(MEDIA_ESTREITA);
    this.estreita.set(consulta.matches);
    const ouvinte = (e: { matches: boolean }) => this.estreita.set(e.matches);
    consulta.addEventListener('change', ouvinte);
    this.destroyRef.onDestroy(() => consulta.removeEventListener('change', ouvinte));
  }

  // D18: a equipe que olha o painel do cliente abre as telas dela, no mesmo cliente.
  protected irParaAsTelasDaEquipe(): void {
    this.painelService.telasDaEquipe.set(true);
    void this.router.navigateByUrl('/');
  }
}
