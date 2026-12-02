package br.com.confirmia.assistente.agenda;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Os indicadores da agenda de um período (AG8, DG8.3), derivados na hora de {@code agenda_evento}, {@code agenda_compromisso} e {@code agenda_ocupacao}. Só números: nenhum nome nem telefone.
 * Os percentuais têm uma casa e são {@code null} quando o denominador é zero.
 */
public record Indicadores(PorOrigem marcados, ForaDoHorarioDaIa foraDoHorario, PorOrigem remarcados, PorOrigem cancelados, long expirados,
		Confirmacao confirmacao, Faltas faltas,
		long recuperadosPelaEspera, List<OcupacaoDoProfissional> ocupacao) {

	/** Uma contagem por quem fez. */
	public record PorOrigem(long ia, long painel, long grupo) {

		public long total() {
			return ia + painel + grupo;
		}

		PorOrigem mais(PorOrigem outro) {
			return new PorOrigem(ia + outro.ia, painel + outro.painel, grupo + outro.grupo);
		}
	}

	/** Dos marcados pela IA, os de fora do horário de atendimento, com a divisão (feriado, fim de semana, noite) e o percentual sobre os marcados pela IA. */
	public record ForaDoHorarioDaIa(long total, @Nullable Double percentual, long feriado, long fimDeSemana, long noite) {

		public static ForaDoHorarioDaIa de(long marcadosPelaIa, long feriado, long fimDeSemana, long noite) {
			long total = feriado + fimDeSemana + noite;
			return new ForaDoHorarioDaIa(total, Indicadores.percentual(total, marcadosPelaIa), feriado, fimDeSemana, noite);
		}
	}

	/** Das confirmações pedidas (compromissos com início no período), as que o contato confirmou antes do início. */
	public record Confirmacao(long pedidas, long confirmadas, @Nullable Double taxa) {

		public static Confirmacao de(long pedidas, long confirmadas) {
			return new Confirmacao(pedidas, confirmadas, Indicadores.percentual(confirmadas, pedidas));
		}
	}

	/** Atendidos, faltas e a taxa de faltas sobre atendidos mais faltas; "sem registro" são os passados que nem foram atendidos nem faltaram. */
	public record Faltas(long atendidos, long faltas, @Nullable Double taxa, long semRegistro) {

		public static Faltas de(long atendidos, long faltas, long semRegistro) {
			return new Faltas(atendidos, faltas, Indicadores.percentual(faltas, atendidos + faltas), semRegistro);
		}
	}

	/** A ocupação de um profissional: minutos ocupados sobre os minutos de expediente. */
	public record OcupacaoDoProfissional(long recursoId, String nome, long minutosDeExpediente, long minutosOcupados, @Nullable Double percentual) {
	}

	static @Nullable Double percentual(long parte, long todo) {
		if (todo <= 0) {
			return null;
		}
		return BigDecimal.valueOf(parte * 100.0 / todo).setScale(1, RoundingMode.HALF_UP).doubleValue();
	}

	/** A soma de várias agendas (os percentuais saem das somas); a ocupação por profissional só se junta. */
	public static Indicadores somar(List<Indicadores> partes) {
		PorOrigem marcados = new PorOrigem(0, 0, 0);
		PorOrigem remarcados = marcados;
		PorOrigem cancelados = marcados;
		long expirados = 0;
		long feriado = 0;
		long fimDeSemana = 0;
		long noite = 0;
		long pedidas = 0;
		long confirmadas = 0;
		long atendidos = 0;
		long faltou = 0;
		long semRegistro = 0;
		long recuperados = 0;
		var ocupacao = new ArrayList<OcupacaoDoProfissional>();
		for (Indicadores i : partes) {
			marcados = marcados.mais(i.marcados);
			remarcados = remarcados.mais(i.remarcados);
			cancelados = cancelados.mais(i.cancelados);
			expirados += i.expirados;
			feriado += i.foraDoHorario.feriado;
			fimDeSemana += i.foraDoHorario.fimDeSemana;
			noite += i.foraDoHorario.noite;
			pedidas += i.confirmacao.pedidas;
			confirmadas += i.confirmacao.confirmadas;
			atendidos += i.faltas.atendidos;
			faltou += i.faltas.faltas;
			semRegistro += i.faltas.semRegistro;
			recuperados += i.recuperadosPelaEspera;
			ocupacao.addAll(i.ocupacao);
		}
		return new Indicadores(marcados, ForaDoHorarioDaIa.de(marcados.ia, feriado, fimDeSemana, noite), remarcados, cancelados, expirados,
				Confirmacao.de(pedidas, confirmadas),
				Faltas.de(atendidos, faltou, semRegistro), recuperados, List.copyOf(ocupacao));
	}
}
