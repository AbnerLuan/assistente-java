package br.com.confirmia.assistente.central;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.CentralDoCerebro;
import br.com.confirmia.assistente.agentes.DadosDaConversa;
import br.com.confirmia.assistente.agentes.ExecutorDeFerramenta;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A integração com a Central no cérebro do agente: as definições das ferramentas {@code central_*} ({@code central/ferramentas.json}),
 * os executores ({@link ExecutoresDaCentral}), a regra de em que conversa valem ({@link PermissaoDaCentral}) e o turno em volta do
 * laço ({@link TurnosDaCentral}). Só no PESSOAL. Os executores só rodam na conversa do dono da Central, no número principal
 * (garantia 6), e nada que volta ao modelo leva o token.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class FerramentasDaCentral implements CentralDoCerebro {

	private final PermissaoDaCentral permissao;
	private final TurnosDaCentral turnos;
	private final ExecutoresDaCentral executores;
	private final List<JsonNode> ferramentas;

	FerramentasDaCentral(PermissaoDaCentral permissao, TurnosDaCentral turnos, ExecutoresDaCentral executores) {
		this.permissao = permissao;
		this.turnos = turnos;
		this.executores = executores;
		this.ferramentas = carregarFerramentas();
	}

	private static List<JsonNode> carregarFerramentas() {
		try (InputStream entrada = FerramentasDaCentral.class.getResourceAsStream("/central/ferramentas.json")) {
			var lista = new ArrayList<JsonNode>();
			JsonMapper.builder().build().readTree(new String(entrada.readAllBytes(), StandardCharsets.UTF_8)).forEach(lista::add);
			return List.copyOf(lista);
		}
		catch (IOException erro) {
			throw new IllegalStateException("central/ferramentas.json ilegível", erro);
		}
	}

	@Override
	public List<JsonNode> ferramentas() {
		return ferramentas;
	}

	@Override
	public Map<String, ExecutorDeFerramenta> executores() {
		return executores.porNome();
	}

	/** Individual, do dono, no número principal. */
	@Override
	public boolean conversaPermitida(DadosDaConversa conversa) {
		return permissao.conversaPermitida(conversa);
	}

	@Override
	public Object iniciarTurno(String mensagemId) {
		return turnos.iniciar(mensagemId);
	}

	@Override
	public void encerrarTurno(Object marcador) {
		turnos.encerrar(marcador);
	}
}
