import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { EMPTY, catchError, filter, fromEvent, merge, switchMap, timer } from 'rxjs';
import { SituacaoDaConta } from '../core/api';
import { AuthService } from '../core/auth.service';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { PassosDoCadastro } from '../shared/entrada/passos-do-cadastro';
import { ContaService } from './conta.service';

const INTERVALO_DA_CONSULTA_MS = 30_000;

// Spec C, C2 e C3 (D9, D15) e spec U (U2): o cliente pendente entra e fica aqui até a equipe ativar a conta. A tela diz o que falta: o formulário de ativação (que se preenche em passos) e, depois
// de enviado, a análise da equipe. Quando a situação deixa de ser "pendente" a tela leva para o painel. Na moldura da marca: uma ação principal de largura cheia e "Sair" como link.
@Component({
  selector: 'app-aguardando-page',
  imports: [MolduraDeEntrada, PassosDoCadastro, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .espera__acoes {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-3);
    }
    .espera__etapas {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-1);
    }
  `,
  template: `
    <app-moldura-de-entrada>
      @if (ativada()) {
        <div class="dr-cabecalho" role="status" data-aguardando data-conta-ativada>
          <h1 class="dr-titulo" id="aguardando-titulo">Sua conta foi ativada</h1>
          <p class="dr-subtitulo">A equipe do Deu Retorno liberou o seu acesso.</p>
        </div>
        <div class="espera__acoes">
          <a class="dr-botao" href="/" data-entrar-no-painel (click)="$event.preventDefault(); entrar()"
            >Entrar no painel</a
          >
        </div>
      } @else {
      <div class="dr-cabecalho" role="status" data-aguardando>
        @if (situacao(); as s) {
          @if (s.formulario === 'enviado') {
            <h1 class="dr-titulo" id="aguardando-titulo" data-em-analise>
              Recebemos o seu cadastro
            </h1>
            <p class="dr-subtitulo">
              A equipe do Deu Retorno está analisando. Avisaremos por e-mail quando a conta estiver
              ativa; depois é só entrar.
            </p>
          } @else {
            <h1 class="dr-titulo" id="aguardando-titulo" data-falta-formulario>
              Falta contar sobre a clínica
            </h1>
            <p class="dr-subtitulo">
              Para ativar a conta, preencha o formulário de ativação. Leva poucos minutos e você
              pode parar e continuar depois.
            </p>
          }
        } @else {
          <h1 class="dr-titulo" id="aguardando-titulo">Estamos preparando a sua conta</h1>
        }
      </div>
      @if (situacao(); as s) {
        <app-passos-do-cadastro titulo="Onde você está" [atual]="passoAtual()" />
        <div class="espera__etapas" data-etapas>
          <p class="dr-nota" data-etapa="email">E-mail confirmado</p>
          <p class="dr-nota" data-etapa="formulario">
            Formulário de ativação:
            {{
              s.formulario === 'enviado'
                ? 'enviado'
                : s.formulario === 'rascunho'
                  ? 'em andamento'
                  : 'não preenchido'
            }}
          </p>
          <p class="dr-nota" data-etapa="equipe">
            Aprovação da equipe:
            {{ s.formulario === 'enviado' ? 'em análise' : 'depois do formulário' }}
          </p>
        </div>
      }
      @if (situacao(); as s) {
        @if (s.formulario === 'enviado') {
          <section class="espera__etapas" data-proximos-passos>
            <p class="dr-nota" data-o-que-acontece>
              Agora a equipe confere os dados do formulário e configura a IA da sua clínica.
            </p>
            <p class="dr-nota" data-prazo>A equipe responde em até 24 horas.</p>
            <p class="dr-nota" data-deixe-pronto>
              Enquanto isso, deixe pronto: o celular da clínica em mãos, para ler o QR Code do
              WhatsApp, e a pessoa que vai revisar as instruções da IA.
            </p>
            <p class="dr-nota" data-suporte>
              Dúvidas? Fale com a gente:
              <a
                class="dr-link-alvo"
                data-suporte-email
                [href]="'mailto:' + (s.suporte?.email ?? emailDoSuporte)"
                >{{ s.suporte?.email ?? emailDoSuporte }}</a
              >
              @if (s.suporte?.whatsapp; as numero) {
                ou
                <a
                  class="dr-link-alvo"
                  data-suporte-whatsapp
                  [href]="'https://wa.me/' + numero"
                  target="_blank"
                  rel="noopener"
                  >WhatsApp</a
                >
              }
            </p>
          </section>
        }
      }
      <div class="espera__acoes">
        @if (situacao(); as s) {
          @if (s.formulario !== 'enviado') {
            <a class="dr-botao" routerLink="/conta/ativacao" data-preencher>
              {{
                s.formulario === 'rascunho' ? 'Continuar o formulário' : 'Preencher o formulário'
              }}
            </a>
          }
        }
        <a class="dr-link-alvo" href="" data-sair (click)="$event.preventDefault(); auth.sair()"
          >Sair</a
        >
      </div>
      }
    </app-moldura-de-entrada>
  `,
})
export class AguardandoPage {
  protected readonly emailDoSuporte = 'contato@deuretorno.com.br';
  private readonly router = inject(Router);
  protected readonly auth = inject(AuthService);
  protected readonly situacao = signal<SituacaoDaConta | null>(null);
  // Spec Q1 (A3): a equipe aprovou enquanto a tela estava aberta; a tela diz e oferece a entrada em vez de redirecionar mudo
  protected readonly ativada = signal(false);
  private readonly conta = inject(ContaService);
  // O e-mail já foi confirmado: o passo da vez é o formulário e, enviado, a equipe
  protected readonly passoAtual = computed(() =>
    this.situacao()?.formulario === 'enviado' ? 2 : 1,
  );

  constructor() {
    this.conta.situacao().subscribe({
      next: (s) => {
        this.situacao.set(s);
        if (s.situacao === 'ativo') void this.router.navigateByUrl('/');
      },
      error: () => void this.router.navigate(['/login']),
    });
    // A3: consulta de novo a cada 30 s e quando a aba volta a ficar visível; para ao destruir a tela. Falha de uma consulta não derruba a tela
    merge(
      timer(INTERVALO_DA_CONSULTA_MS, INTERVALO_DA_CONSULTA_MS),
      fromEvent(document, 'visibilitychange').pipe(filter(() => document.visibilityState === 'visible')),
    )
      .pipe(
        filter(() => !this.ativada()),
        switchMap(() => this.conta.situacao().pipe(catchError(() => EMPTY))),
        takeUntilDestroyed(),
      )
      .subscribe((s) => {
        this.situacao.set(s);
        if (s.situacao === 'ativo') this.ativada.set(true);
      });
  }

  protected entrar(): void {
    void this.router.navigateByUrl('/');
  }
}
