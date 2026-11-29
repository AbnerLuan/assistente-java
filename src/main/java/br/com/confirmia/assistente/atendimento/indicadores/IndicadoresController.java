package br.com.confirmia.assistente.atendimento.indicadores;

import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.cliente.PainelDoCliente;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import jakarta.servlet.http.HttpServletRequest;

/**
 * As três rotas de indicadores (rotas.py:813-857). Ordem do FastAPI (D9): o 422 do pydantic, o período (422 com texto), o 404 do
 * número e só então o cálculo (onde o Python pode dar 500). Só leitura.
 */
@RestController
@NoPerfilAtendimento
class IndicadoresController {

	private static final int LIMITE_DATA = 40;
	private static final String ROTA = "/api/atendimento/indicadores";

	private final CalculoDosIndicadores calculo;
	private final SaudeESombra saudeESombra;
	private final SemRespostaAgora semResposta;
	private final CsvDosIndicadores csv;
	private final NumerosDoPerfil doPerfil;
	private final Permissoes permissoes;
	private final PainelDoCliente painelDoCliente;

	IndicadoresController(CalculoDosIndicadores calculo, SaudeESombra saudeESombra, SemRespostaAgora semResposta,
			CsvDosIndicadores csv, NumerosDoPerfil doPerfil, Permissoes permissoes, PainelDoCliente painelDoCliente) {
		this.painelDoCliente = painelDoCliente;
		this.permissoes = permissoes;
		this.calculo = calculo;
		this.saudeESombra = saudeESombra;
		this.semResposta = semResposta;
		this.csv = csv;
		this.doPerfil = doPerfil;
	}

	private record Pedido(String desde, String ate, Long numeroId, boolean soSaude) {
	}

	private static Pedido ler(HttpServletRequest requisicao, boolean comSoSaude) {
		var erros = new Erros();
		String desde = Pydantic.textoDaConsulta(requisicao, erros, "desde", LIMITE_DATA);
		String ate = Pydantic.textoDaConsulta(requisicao, erros, "ate", LIMITE_DATA);
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, Long.MAX_VALUE);
		Boolean soSaude = comSoSaude ? Pydantic.booleanoDaConsulta(requisicao, erros, "so_saude") : null;
		erros.lancarSeHouver();
		return new Pedido(desde, ate, numeroId, soSaude != null && soSaude);
	}

	private PeriodoDosIndicadores.Periodo periodo(Pedido p) {
		try {
			return PeriodoDosIndicadores.periodo(p.desde(), p.ate(), calculo.hoje());
		}
		catch (PeriodoDosIndicadores.PeriodoInvalido invalido) {
			throw new ErroHttp(422, invalido.getMessage());
		}
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	Map<String, Object> indicadores(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		Pedido p = ler(requisicao, true);
		var periodo = periodo(p);
		if (p.numeroId() != null) {
			doPerfil.numeroExistente(p.numeroId());
		}
		PeriodoDosIndicadores.conferirExtremos(periodo, p.soSaude());
		boolean doCliente = soParaOCliente(sessao);
		if (p.soSaude()) {
			if (doCliente) {
				// Spec O, O4: a saúde do sistema é só da equipe
				throw new ErroHttp(403, "atendimento_indicadores");
			}
			return saudeESombra.soSaude(periodo, p.numeroId());
		}
		PeriodoDosIndicadores.anterior(periodo);
		var corpo = calculo.indicadores(periodo, p.numeroId());
		return doCliente ? semOTecnico(corpo) : corpo;
	}

	/** Usuário de cliente (não a equipe, nem a sessão de acesso dela, nem a instalação): o que é técnico fica só para a equipe (spec O, O4). */
	private boolean soParaOCliente(Sessao sessao) {
		return painelDoCliente.ativo() && !permissoes.daInstalacao() && !sessao.dono();
	}

	/** Tira saúde do sistema, sombra e todo p90 (de tempos e de duração): o resto da conta segue igual. */
	private static Map<String, Object> semOTecnico(Map<String, Object> corpo) {
		var saida = new java.util.LinkedHashMap<String, Object>();
		corpo.forEach((chave, valor) -> {
			if (!"saude".equals(chave) && !"sombra".equals(chave)) {
				saida.put(chave, semP90(valor));
			}
		});
		return saida;
	}

	private static Object semP90(Object valor) {
		if (valor instanceof Map<?, ?> mapa) {
			var copia = new java.util.LinkedHashMap<String, Object>();
			mapa.forEach((k, v) -> {
				if (!"p90_s".equals(k) && !"p90".equals(k)) {
					copia.put(String.valueOf(k), semP90(v));
				}
			});
			return copia;
		}
		if (valor instanceof java.util.List<?> lista) {
			return lista.stream().map(IndicadoresController::semP90).toList();
		}
		return valor;
	}

	@GetMapping(ROTA + "/sem-resposta")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	Map<String, Object> semResposta(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, Long.MAX_VALUE);
		Long limite = Pydantic.inteiroDaConsulta(requisicao, erros, "limite", 1, 200);
		erros.lancarSeHouver();
		if (numeroId != null) {
			doPerfil.numeroExistente(numeroId);
		}
		var corpo = semResposta.listar(numeroId, limite == null ? 50 : limite.intValue());
		if (!permissoes.veTextoDasMensagens(sessao)) {
			// Spec P, D17.1: sem atendimento_conversas (fora da instalação) a prévia da mensagem sai null
			for (Object conversa : (java.util.List<?>) java.util.Objects.requireNonNull(corpo.get("conversas"))) {
				@SuppressWarnings("unchecked")
				var item = (Map<String, Object>) conversa;
				item.put("ultima_mensagem", null);
			}
		}
		return corpo;
	}

	@GetMapping("/api/atendimento/indicadores.csv")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	ResponseEntity<byte[]> csv(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		if (painelDoCliente.ativo() && !permissoes.daInstalacao() && !sessao.dono()) {
			// Spec P, D7: sem CSV para o usuário do cliente (é da Visão geral da equipe); a equipe no "ver como" baixa, e com a chave desligada nada muda
			throw new ErroHttp(403, "atendimento_indicadores");
		}
		Pedido p = ler(requisicao, false);
		var periodo = periodo(p);
		if (p.numeroId() != null) {
			doPerfil.numeroExistente(p.numeroId());
		}
		PeriodoDosIndicadores.conferirExtremos(periodo, false);
		byte[] corpo = csv.csv(periodo, p.numeroId());
		String nome = "indicadores-" + periodo.desde() + "-a-" + periodo.ate() + ".csv";
		return ResponseEntity.ok()
				.contentType(MediaType.parseMediaType("text/csv; charset=utf-8"))
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + nome + "\"")
				.body(corpo);
	}
}
