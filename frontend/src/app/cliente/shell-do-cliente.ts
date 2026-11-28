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
import { interval } from 'rxjs';
import { AguardandoService } from '../atendimento/aguardando.service';
import { AuthService } from '../core/auth.service';
import { NumerosService } from '../numeros/numeros.service';
import { FaixaDaCobrancaService } from './faixa-de-cobranca.service';
import { FaixaVerComo } from './faixa-ver-como/faixa-ver-como';
import { IdentidadeService } from './identidade.service';
import { ItemDoMenuDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { TemaService } from './tema.service';
import { UsoService } from './uso.service';

// Spec P, D10: abaixo de 1024 px a barra fica embaixo (Início, Conversas, Esperando você e Mais); a partir dela, menu lateral com os mesmos itens.
const MEDIA_ESTREITA = '(max-width: 63.999rem)';

interface ItemDaBarra {
  id: 'inicio' | 'conversas' | 'esperando';
  rota: string;
  rotulo: string;
  icone: string;
  exato: boolean;
}

// O estado do WhatsApp se relê neste intervalo para a faixa "desconectado" (spec P, D8)
export const INTERVALO_DO_WHATSAPP_MS = 15_000;

// Configurar a IA, Meu WhatsApp e Equipe (P4) ficam no "Mais" do celular e no menu lateral (spec P, P2, D10)
// Plano e pagamento e Ajuda (P3) são de qualquer usuário do cliente, como a Minha conta: não dependem de função
interface ItemDoMais {
  id: 'configurar' | 'whatsapp' | 'relatorios' | 'equipe' | 'plano' | 'ajuda';
  rota: string;
  rotulo: string;
  icone: string;
  sempre?: boolean;
}

const ITENS_DO_MAIS: ItemDoMais[] = [
  {
    id: 'configurar',
    rota: '/cliente/configurar',
    rotulo: 'Configurar a IA',
    icone: 'pi-sliders-h',
  },
  { id: 'whatsapp', rota: '/cliente/whatsapp', rotulo: 'Meu WhatsApp', icone: 'pi-whatsapp' },
  { id: 'relatorios', rota: '/cliente/relatorios', rotulo: 'Relatórios', icone: 'pi-chart-bar' },
  { id: 'equipe', rota: '/cliente/equipe', rotulo: 'Equipe', icone: 'pi-users' },
  {
    id: 'plano',
    rota: '/cliente/plano',
    rotulo: 'Plano e pagamento',
    icone: 'pi-credit-card',
    sempre: true,
  },
  {
    id: 'ajuda',
    rota: '/cliente/ajuda',
    rotulo: 'Ajuda',
    icone: 'pi-question-circle',
    sempre: true,
  },
];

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
  imports: [RouterOutlet, RouterLink, RouterLinkActive, FaixaVerComo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'cliente-app' },
  styleUrl: './shell-do-cliente.css',
  template: `
    @if (painel()?.ver_como || auth.emModoAcesso()) {
      <app-faixa-ver-como />
    }
    <header class="cliente-topo">
      @if (identidade.logoUrl(); as logo) {
        <img class="cliente-topo__logo" [src]="logo" alt="" data-logo />
      }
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

    @if (whatsappDesconectado()) {
      <div class="otz-mensagem otz-mensagem--erro cliente-faixa" role="alert" data-faixa="whatsapp">
        <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
        <span>Seu WhatsApp está desconectado: a IA não está respondendo.</span>
        @if (painelService.temNoMenu('whatsapp')) {
          <a class="otz-botao cliente-faixa__acao" routerLink="/cliente/whatsapp" data-reconectar
            >Reconectar</a
          >
        }
      </div>
    } @else if (faixa(); as f) {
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
    } @else if (faixaDeUso(); as u) {
      <div
        class="otz-mensagem cliente-faixa"
        [class.otz-mensagem--alerta]="u.tom === 'alerta'"
        [class.otz-mensagem--erro]="u.tom === 'erro'"
        role="status"
        data-faixa="uso"
      >
        <i class="pi pi-info-circle" aria-hidden="true"></i>
        <span>{{ u.texto }}</span>
        <a class="otz-botao cliente-faixa__acao" routerLink="/cliente/plano" data-ver-uso
          >Ver o uso</a
        >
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
          @for (item of itensDoMais(); track item.id) {
            <a
              class="cliente-item"
              [routerLink]="item.rota"
              routerLinkActive="cliente-item--ativo"
              [attr.data-item]="item.id"
            >
              <i class="pi" [class]="item.icone" aria-hidden="true"></i
              ><span>{{ item.rotulo }}</span>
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
        @if (auth.acessoEncerrado()) {
          <p class="cliente-rodape" data-acesso-encerrado>
            O acesso da equipe a este cliente terminou.
          </p>
        } @else {
          <router-outlet />
        }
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
          @for (item of itensDoMais(); track item.id) {
            <a
              class="cliente-item"
              [routerLink]="item.rota"
              (click)="maisAberto.set(false)"
              [attr.data-item]="item.id"
            >
              <i class="pi" [class]="item.icone" aria-hidden="true"></i
              ><span>{{ item.rotulo }}</span>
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
  protected readonly painelService = inject(PainelDoClienteService);
  private readonly numeros = inject(NumerosService);
  private readonly cobranca = inject(FaixaDaCobrancaService);
  protected readonly identidade = inject(IdentidadeService);
  private readonly uso = inject(UsoService);
  private readonly tema = inject(TemaService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly painel = this.painelService.painel;
  protected readonly faixa = this.cobranca.faixa;
  protected readonly faixaDeUso = this.uso.faixa;
  protected readonly maisAberto = signal(false);
  protected readonly estreita = signal(true);

  protected readonly nomeDaClinica = computed(() => {
    const c = this.painel()?.cliente;
    return c?.nome_exibicao?.trim() || c?.nome || '';
  });
  // Só o que o servidor diz que existe para esta pessoa (as funções dela)
  protected readonly itens = computed(() =>
    ITENS.filter((i) => this.painelService.temNoMenu(i.id)),
  );

  protected readonly itensDoMais = computed(() =>
    ITENS_DO_MAIS.filter(
      (i) => i.sempre || this.painelService.temNoMenu(i.id as ItemDoMenuDoCliente),
    ),
  );
  // Algum número ativo do cliente desconectado: a IA não responde (D8). Sem número ainda, ou sem leitura, nada a avisar
  protected readonly whatsappDesconectado = computed(() =>
    this.numeros.lista().some((n) => n.ativo && n.status === 'desconectado'),
  );

  constructor() {
    this.acompanharALargura();
    this.acompanharOWhatsapp();
    this.cobranca.carregar();
    this.uso.carregar();
    // O tema do painel (spec T): o padrão já na abertura, o do cliente quando a identidade responder; sai junto com o casco
    this.tema.iniciar();
    // O logo da clínica (P3): baixa quando o painel diz que há, e de novo se o painel mudar
    effect(() => {
      const temLogo = this.painel()?.cliente?.tem_logo;
      untracked(() => (temLogo ? this.identidade.carregarLogo() : this.identidade.soltar()));
    });
    // O contador do "Esperando você" só existe para quem pode ver a fila
    effect(() => {
      const ativo = this.painelService.temNoMenu('esperando');
      untracked(() => this.aguardando.acompanhar(ativo));
    });
    this.destroyRef.onDestroy(() => {
      this.aguardando.acompanhar(false);
      this.cobranca.limpar();
      this.uso.limpar();
      this.identidade.soltar();
      this.tema.limpar();
    });
  }

  // O shell já relê os números a cada 15 s (só para quem tem Meu WhatsApp no menu) para a faixa "desconectado" aparecer e sumir sozinha
  private acompanharOWhatsapp(): void {
    effect((limpar) => {
      if (!this.painelService.temNoMenu('whatsapp')) return;
      untracked(() => this.numeros.carregar(true));
      const assinatura = interval(INTERVALO_DO_WHATSAPP_MS).subscribe(() =>
        this.numeros.carregar(true),
      );
      limpar(() => assinatura.unsubscribe());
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
