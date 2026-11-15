package br.com.confirmia.assistente.numeros.banco;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** validar_destino do rotas.py com os DESTINOS e os módulos registrados de cada perfil. */
@Component
public class DestinosDeNumero {

	private static final List<String> TIPOS_PESSOAL = List.of("AGENTE", "SERVICO");
	private static final List<String> TIPOS_ATENDIMENTO = List.of("MODULO");
	private static final List<String> MODULOS_ATENDIMENTO = List.of("atendimento");

	private final JdbcClient jdbc;

	public DestinosDeNumero(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void validar(Destino d, boolean atendimento) {
		List<String> tipos = atendimento ? TIPOS_ATENDIMENTO : TIPOS_PESSOAL;
		if (!tipos.contains(d.tipo())) {
			throw new ErroDeRegra(422, "Tipo de destino desconhecido: " + d.tipo() + ". Existem: " + lista(tipos));
		}
		if (d.tipo().equals("MODULO")) {
			if (d.id() != null) {
				throw new ErroDeRegra(422, "O destino MODULO não leva id: informe só o módulo");
			}
			List<String> modulos = atendimento ? MODULOS_ATENDIMENTO : List.of();
			if (d.modulo() == null || !modulos.contains(d.modulo())) {
				throw new ErroDeRegra(422, "Módulo desconhecido: " + (d.modulo() == null ? "None" : d.modulo()) + ". Existem: " + lista(modulos));
			}
			return;
		}
		if (d.modulo() != null) {
			throw new ErroDeRegra(422, "O destino " + d.tipo() + " não leva módulo");
		}
		if (d.id() == null) {
			throw new ErroDeRegra(422, "O destino " + d.tipo() + " precisa do id");
		}
		String tabela = d.tipo().equals("AGENTE") ? "agente" : "servico";
		var ativo = jdbc.sql("SELECT ativo FROM " + tabela + " WHERE id = ?").param(d.id())
				.query((rs, i) -> rs.getInt(1) != 0).optional();
		if (ativo.isEmpty()) {
			throw new ErroDeRegra(422, d.tipo() + " " + d.id() + " não existe");
		}
		if (!ativo.get()) {
			throw new ErroDeRegra(409, d.tipo() + " " + d.id()
					+ " está inativo: ative-o antes de apontar uma conversa para ele");
		}
	}

	/** repr de list[str] do Python: ['A', 'B']. */
	private static String lista(List<String> itens) {
		return itens.stream().map(s -> "'" + s + "'").collect(Collectors.joining(", ", "[", "]"));
	}
}
