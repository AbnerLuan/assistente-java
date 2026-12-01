import { ChangeDetectionStrategy, Component, inject, viewChild } from '@angular/core';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { AbaConexao } from '../numeros/numero/aba-conexao';

// O termo e a regra de "em dia" moram na aba Conexão (spec O, O3); as páginas e os testes de antes seguem importando daqui
export { AVISO_DO_TERMO_ATUALIZADO, TERMO_DE_RISCO, termoEmDia } from '../numeros/numero/aba-conexao';

// Meu WhatsApp (spec P, P2, D8; spec O, O3): o número do negócio, conectado ou não, e o caminho para conectar ou reconectar com o QR em tela cheia. É só a aba Conexão da página do
// número, a mesma da equipe: o termo de conexão vem antes de conectar, e desligar, desconectar e apagar um número com histórico são da equipe (não há botão para isso e o servidor recusa: 403). Uma única exceção (spec P1): o responsável pode "Desistir deste número" que nunca conectou e não tem conversa, para a vaga do limite não ficar presa.
// A equipe que olha o painel do cliente pelo "ver como" ganha, no cartão de cada número, o link para a página dele com todas as abas (U5, lote 7, U20a).
@Component({
  selector: 'app-whatsapp-do-cliente',
  imports: [AbaConexao],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.wa-com-aceite]': 'conexao()?.termoPendente() != null' },
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Meu WhatsApp</h1>

    <app-aba-conexao />
  `,
})
export class WhatsappPage {
  protected readonly conexao = viewChild(AbaConexao);

  constructor() {
    // U4: a frase da IA em cada número vem do painel, que muda fora da tela (conexão, modo, limite): relê ao abrir
    inject(PainelDoClienteService).carregar(true).subscribe();
  }
}
