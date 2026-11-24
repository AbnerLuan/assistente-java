package br.com.confirmia.assistente.admins;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/** /api/admins (rotas.py:1869-1895): quem pode usar comandos em grupos. Global por desenho do schema: uma pessoa, sem número. */
@RestController
class AdminsController {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private final JdbcClient jdbc;
	private final Clock relogio;

	AdminsController(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	@GetMapping("/api/admins")
	@ExigePermissao(funcao = "admins_whatsapp", nivel = "ver")
	List<Map<String, Object>> listar() {
		return jdbc.sql("SELECT * FROM admin ORDER BY criado_em").query((rs, n) -> linha(rs.getString("jid"), rs.getString("criado_em"))).list();
	}

	@PostMapping("/api/admins")
	@ExigePermissao(funcao = "admins_whatsapp", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> adicionar(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode corpo = Pydantic.corpoJson(requisicao, erros);
		String bruto = null;
		if (corpo != null) {
			JsonNode obj = Pydantic.objeto(erros, Pydantic.loc("body"), corpo);
			if (obj != null) {
				JsonNode no = obj.get("jid");
				if (no == null) {
					Pydantic.faltando(erros, Pydantic.loc("body", "jid"));
				}
				else {
					bruto = Pydantic.texto(erros, Pydantic.loc("body", "jid"), no, false, null, null, null);
				}
			}
		}
		erros.lancarSeHouver();

		String jid = Jids.normalizar(bruto);
		if (jid.endsWith("@g.us")) {
			throw new ErroHttp(422, "Admin é uma pessoa, não um grupo");
		}
		jdbc.sql("INSERT INTO admin (jid, criado_em) VALUES (?, ?) ON CONFLICT DO NOTHING").params(jid,
				LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS)).update();
		var admin = jdbc.sql("SELECT * FROM admin WHERE jid = ?").param(jid)
				.query((rs, n) -> linha(rs.getString("jid"), rs.getString("criado_em"))).single();
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(admin);
	}

	@DeleteMapping("/api/admins/{jid}")
	@ExigePermissao(funcao = "admins_whatsapp", nivel = "editar")
	ResponseEntity<Void> remover(@PathVariable("jid") String jid) {
		if (jdbc.sql("DELETE FROM admin WHERE jid = ?").param(Jids.normalizar(jid)).update() == 0) {
			throw new ErroHttp(404, "Admin não encontrado");
		}
		return ResponseEntity.noContent().build();
	}

	private static Map<String, Object> linha(String jid, String criadoEm) {
		var linha = new LinkedHashMap<String, Object>();
		linha.put("jid", jid);
		linha.put("criado_em", criadoEm);
		return linha;
	}
}
