package br.com.confirmia.assistente.numeros;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;

import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes;

/**
 * Um número como o painel o recebe (sem {@code bot_lid}). {@code motivo}, {@code proxima_tentativa} e {@code aviso} vêm da situação em
 * memória da conexão e ficam {@code null} em repouso. {@code conexao} (conectado, conectando, desconectado) é o estado que o painel mostra (spec U5 lote 2); {@code status} segue o gravado.
 */
public record NumeroSaida(long id, String instancia, String apelido, String telefone, String status,
		@JsonProperty("status_em") String statusEm, boolean principal, boolean ativo,
		@JsonProperty("destino_padrao") @Nullable DestinoPadrao destinoPadrao, long conversas, String motivo,
		@JsonProperty("proxima_tentativa") String proximaTentativa, String aviso, String conexao) {

	/** O destino padrão do número, ou {@code destino_padrao: null} quando não há. */
	public record DestinoPadrao(String tipo, @Nullable Long id, String modulo) {
	}

	static NumeroSaida de(Numero n, EstadoDasConexoes.Situacao situacao) {
		@Nullable
		DestinoPadrao destino = n.destinoTipo() == null ? null : new DestinoPadrao(n.destinoTipo(), n.destinoId(), n.destinoModulo());
		return new NumeroSaida(n.id(), n.instancia(), n.apelido(), n.telefone(), n.status(), n.statusEm(), n.principal(), n.ativo(),
				destino, n.conversas(), situacao.motivo(), situacao.proximaTentativa(), situacao.aviso(), situacao.conexao());
	}
}
