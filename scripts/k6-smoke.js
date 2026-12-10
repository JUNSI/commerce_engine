import http from 'k6/http';
import { check } from 'k6';

export const options = {
    vus: 50,
    duration: '60s',
};

export default function () {
    const res = http.get('http://localhost:8080/actuator/health');
    check(res, {
        'status is 200': (r) => r.status === 200,
        'response time < 500ms': (r) => r.timings.duration < 500,
    });
}
