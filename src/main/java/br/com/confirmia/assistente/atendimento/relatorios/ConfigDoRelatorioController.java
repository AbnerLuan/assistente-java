package br.com.confirmia.assistente.atendimento.relatorios;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * {@code GET|PUT /api/cliente/relatorios/config} (spec R, R3, D8): o valor médio de uma avaliação, em centavos inteiros. Função {@code cliente_relatorio} (a "Recepção" recebe
 * 403; a equipe em "ver como" grava em {@code editar}, e a sessão de acesso é auditada pelo interceptor). A instalação (a operação) recebe 404 e o cliente pendente, 403
 * {@code cliente_pendente}. Com {@code assistente.relatorios.conta-em-reais.ativo} desligada responde 404.
 */
@RestController
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.relatorios.ativo", havingValue = "true")
class ConfigDoRelatorioController {

	private static final String ROTA = "/api/cliente/relatorios/config";
	private static final String CAMPO = "valor_medio_centavos";

	private final ObjectProvider<ConfigDoRelatorio> configs;

	ConfigDoRelatorioController(ObjectProvider<ConfigDoRelatorio> configs) {
		this.configs = configs;
	}

	/** Sem a chave da conta em reais a rota não existe: 404 (o bean da config nem sobe). */
	private ConfigDoRelatorio config() {
		ConfigDoRelatorio config = configs.getIfAvailable();
		if (config == null) {
			throw new ErroHttp(404, "Not Found");
		}
		return config;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_relatorio", nivel = "ver")
	ResponseEntity<Map<String, Object>> obter() {
		return semCache(saida(config().valorMedioCentavos().orElse(null)));
	}

	@PutMapping(ROTA)
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_relatorio", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> gravar(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		var corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		Long valor = null;
		if (corpo != null) {
			Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, Set.of(CAMPO));
			var no = corpo.get(CAMPO);
			if (no == null) {
				Pydantic.faltando(erros, Pydantic.loc("body", CAMPO));
			}
			else {
				// Só inteiro do JSON (texto e real, como 350.0, dão 422): dinheiro em centavos nunca é ponto flutuante
				valor = Pydantic.inteiro(erros, Pydantic.loc("body", CAMPO), no, ConfigDoRelatorio.MINIMO_CENTAVOS, ConfigDoRelatorio.TETO_CENTAVOS);
			}
		}
		erros.lancarSeHouver();
		config().gravar(Objects.requireNonNull(valor), RelatoriosController.emitidoPor(sessao));
		return semCache(saida(valor));
	}

	private static Map<String, Object> saida(@Nullable Long valor) {
		var mapa = new LinkedHashMap<String, Object>();
		mapa.put(CAMPO, valor);
		return mapa;
	}

	private static ResponseEntity<Map<String, Object>> semCache(Map<String, Object> corpo) {
		return ResponseEntity.status(HttpStatus.OK).header("Cache-Control", "no-store").body(corpo);
	}
}
