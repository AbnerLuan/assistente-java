package br.com.confirmia.assistente.cliente;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O uso da IA no mês (spec P, D9), sem dólar: quantas respostas a IA enviou, a franquia do plano (só informa, quem bloqueia é o custo da F3b) e a situação, lida dos avisos de limite
 * que a F3b já grava (80% = {@code alto}, 100% = {@code no_limite}). Nunca devolve o custo, o valor do limite nem o consumo por hora. O mês é o do {@link Clock} (o fuso da instalação).
 */
@Component
@NoPerfilAtendimento
class UsoDoCliente {

	private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("uuuu-MM");

	@JsonPropertyOrder({"mes", "respostas_da_ia", "franquia", "situacao"})
	record Uso(String mes, @JsonProperty("respostas_da_ia") int respostasDaIa, @Nullable Integer franquia, String situacao) {
	}

	private final RepositorioDoPainel repositorio;
	private final PainelDoClienteProperties propriedades;
	private final Clock relogio;

	UsoDoCliente(RepositorioDoPainel repositorio, PainelDoClienteProperties propriedades, Clock relogio) {
		this.repositorio = repositorio;
		this.propriedades = propriedades;
		this.relogio = relogio;
	}

	Uso doMes() {
		LocalDate primeiro = LocalDate.now(relogio).withDayOfMonth(1);
		String periodo = primeiro.format(MES);
		int respostas = repositorio.respostasDaIa(primeiro.toString(), primeiro.plusMonths(1).toString());
		int limiar = repositorio.limiarDoAvisoDeCusto(periodo);
		String situacao = limiar >= 100 ? "no_limite" : limiar > 0 ? "alto" : "normal";
		int franquia = propriedades.franquiaRespostas();
		return new Uso(periodo, respostas, franquia > 0 ? franquia : null, situacao);
	}
}
