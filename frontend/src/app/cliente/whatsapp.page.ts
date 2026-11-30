import { ChangeDetectionStrategy, Component, computed, inject, viewChild } from '@angular/core';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { AbaConexao } from '../numeros/numero/aba-conexao';
import { NumerosService } from '../numeros/numeros.service';

// O termo e a regra de "em dia" moram na aba Conexão (spec O, O3); as páginas e os testes de antes seguem importando daqui
export { AVISO_DO_TERMO_ATUALIZADO, TERMO_DE_RISCO, termoEmDia } from '../numeros/numero/aba-conexao';

// Meu WhatsApp (spec P, P2, D8; spec O, O3): o número do negócio, conectado ou não, e o caminho para conectar ou reconectar com o QR em tela cheia. É só a aba Conexão da página do
// número, a mesma da equipe: o termo de conexão vem antes de conectar, e desligar, desconectar e apagar um número com histórico são da equipe (não há botão para isso e o servidor recusa: 403). Uma única exceção (spec P1): o responsável pode "Desistir deste número" que nunca conectou e não tem conversa, para a vaga do limite não ficar presa.
// A equipe que olha o painel do cliente pelo "ver como" ganha o atalho para a página do número com todas as abas.
@Component({
  selector: 'app-whatsapp-do-cliente',
  imports: [AbaConexao, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.wa-com-aceite]': 'conexao()?.termoPendente() != null' },
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Meu WhatsApp</h1>

    @if (abasDaEquipe().length > 0) {
      <section class="otz-card" aria-labelledby="wa-abas-da-equipe" data-abas-da-equipe>
        <h2 class="otz-secao__titulo" id="wa-abas-da-equipe">WhatsApp e IA (equipe)</h2>
        <p class="otz-kpi__referencia">Quem responde, limites, horário, equipe, contatos e comandos de cada número, com as ações que só a equipe faz.</p>
        @for (n of abasDaEquipe(); track n.id) {
          <a class="otz-botao cliente-alvo" [routerLink]="n.destino" data-abrir-abas [attr.data-numero-abas]="n.id">
            {{ abasDaEquipe().length > 1 ? 'Abrir todas as abas: ' + n.apelido : 'Abrir todas as abas do número' }}
          </a>
        }
      </section>
    }

    <app-aba-conexao />
  `,
})
export class WhatsappPage {
  private readonly auth = inject(AuthService);
  private readonly numeros = inject(NumerosService);
  protected readonly conexao = viewChild(AbaConexao);

  constructor() {
    // U4: a frase da IA em cada número vem do painel, que muda fora da tela (conexão, modo, limite): relê ao abrir
    inject(PainelDoClienteService).carregar(true).subscribe();
  }

  // Só na aba do "ver como": a página completa de cada número (o servidor também barra o usuário do cliente nas rotas dela). Spec O, O7: a equipe opera todos os números
  protected readonly abasDaEquipe = computed(() =>
    this.auth.emModoAcesso()
      ? this.numeros.lista().map((n) => ({ id: n.id, apelido: n.apelido, destino: ['/cliente/whatsapp/numero', n.id] }))
      : [],
  );
}
