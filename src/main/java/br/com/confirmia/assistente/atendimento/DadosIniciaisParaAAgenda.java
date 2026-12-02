package br.com.confirmia.assistente.atendimento;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.DadosIniciaisDaAgenda;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.tempo.HorarioSemanal;

/**
 * O que a agenda padrão copia do atendimento (spec AG1, DA5): o horário e o fuso do número de menor id do cliente com horário não vazio, o nome do negócio e os números. A porta é da agenda e
 * esta é a implementação, para a agenda não depender do atendimento.
 */
@Component
@NoPerfilAtendimento
class DadosIniciaisParaAAgenda implements DadosIniciaisDaAgenda {

	private static final int NOME_MAXIMO = 60;

	private final JdbcClient jdbc;

	DadosIniciaisParaAAgenda(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<Long> numeros() {
		return jdbc.sql("SELECT id FROM numero ORDER BY id").query(Long.class).list();
	}

	private record Horario(String json, String fuso) {
	}

	/** O número de menor id cujo horário tem pelo menos uma faixa de verdade (um horário só com dias vazios ou feriados não serve de expediente). */
	private Optional<Horario> doNumero() {
		var candidatos = jdbc.sql("SELECT horario_json::text AS json, fuso FROM atendimento_config WHERE papel = 'atendimento' ORDER BY numero_id")
				.query((rs, i) -> new Horario(rs.getString("json"), rs.getString("fuso"))).list();
		for (Horario h : candidatos) {
			if (temFaixa(h.json())) {
				return Optional.of(h);
			}
		}
		return Optional.empty();
	}

	private static boolean temFaixa(String json) {
		try {
			var horario = HorarioSemanal.validarHorario(JsonDoPythonLido.ler(json));
			for (int dia = 0; dia < HorarioSemanal.DIAS.size(); dia++) {
				if (!HorarioSemanal.faixasDoDia(horario, dia).isEmpty()) {
					return true;
				}
			}
		}
		catch (RuntimeException ilegivel) {
			// horário que não se lê não serve de expediente
		}
		return false;
	}

	@Override
	public Optional<String> horarioJson() {
		return doNumero().map(Horario::json);
	}

	@Override
	public Optional<String> fuso() {
		return doNumero().map(Horario::fuso);
	}

	@Override
	public String nomeDoNegocio() {
		String exibicao = jdbc.sql("SELECT nome_exibicao FROM painel_do_cliente").query(String.class).optional().orElse("");
		String nome = exibicao.isBlank()
				? jdbc.sql("SELECT nome FROM cliente WHERE id = ?").param(ContextoDoCliente.exigir().valor()).query(String.class).optional().orElse("")
				: exibicao;
		int pontos = nome.codePointCount(0, nome.length());
		return pontos <= NOME_MAXIMO ? nome : nome.substring(0, nome.offsetByCodePoints(0, NOME_MAXIMO));
	}
}
